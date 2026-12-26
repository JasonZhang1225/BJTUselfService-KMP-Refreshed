#!/usr/bin/env python3
"""Mirror one published GitHub release. Never deletes releases, assets or tags."""
import hashlib
import json
import os
from pathlib import Path
import re
import subprocess
import tempfile
import urllib.error
import urllib.parse
import urllib.request

GITHUB_REPO = 'JasonZhang1225/BJTUselfService-KMP-Refreshed'
GITEE_REPO = 'zjg1225/BJTUselfService-KMP-Refreshed'
READY = '<!-- bjtu-mirror-ready:v1 -->'
TEST_MARKER = '<!-- bjtu-mirror-test:v1 -->'
TEST_SOURCE_TAG = 'v1.0.0-gitee-test'
TEST_TARGET_TAG = 'v2.0.0'
MAX_FILE = 100_000_000
# Leave headroom for ordinary repository attachments, which are not listed here.
RELEASE_BUDGET = 900_000_000
EXTENSIONS = {'.apk', '.ipa', '.dmg'}
WINDOWS_SETUP_NAME = re.compile(r'[A-Za-z0-9._-]+-Setup\.exe')
WINDOWS_PATCH_NAME = re.compile(r'[A-Za-z0-9._-]+-win-patch\.zip')


ANDROID_UPDATE = re.compile(r'android-(bjtu_[0-9]+_[0-9]+_[0-9]+)-([1-9][0-9]{0,17})[.](patch|patch[.]manifest|revoke)')


def android_groups(assets):
    groups = {}
    for asset in assets:
        match = ANDROID_UPDATE.fullmatch(asset['name'])
        if not match:
            continue
        base, seq, kind = match.groups()
        group = groups.setdefault((base, int(seq)), set())
        if kind in group or not 0 < asset['size'] <= (2_097_152 if kind == 'patch' else 4096):
            raise MirrorError('Duplicate or oversized Android update')
        group.add(kind)
    if any(parts not in ({"patch", "patch.manifest"}, {"revoke"}) for parts in groups.values()):
        raise MirrorError('Incomplete or conflicting Android update')
    return groups


def append_android(directory):
    tag = os.environ['RELEASE_TAG']
    if (not re.fullmatch(r'v[0-9]+[.][0-9]+[.][0-9]+(?:(?i:Hotfix)[0-9]+|-[A-Za-z0-9.-]+)?', tag)
            or any(x in tag.lower() for x in ('alpha', 'beta')) or tag == TEST_SOURCE_TAG):
        raise MirrorError('Only existing production releases may receive updates')
    files = sorted(directory.iterdir())
    if not files or any(not p.is_file() or p.is_symlink() or not ANDROID_UPDATE.fullmatch(p.name) for p in files):
        raise MirrorError('Unexpected Android artifact')
    additions = [dict(name=p.name, size=p.stat().st_size) for p in files]
    groups = android_groups(additions)
    if len(groups) != 1:
        raise MirrorError('Expected a single signed sequence')
    base, seq = next(iter(groups))
    envelope = next(p for p in files if not p.name.endswith('.patch'))
    fields = envelope.read_text(encoding='ascii').splitlines()[0].split('|')
    if (len(fields) != 9 or fields[0] != base or fields[1] != 'team.bjtuss.bjtuselfservice.kmp'
            or fields[3] != tag or fields[4] != files[0].name or fields[6] != str(seq)
            or seq != int(os.environ['GITHUB_RUN_NUMBER'])):
        raise MirrorError('Wrong Android release binding')
    expected = ['0', 'revoke'] if len(files) == 1 else [
        str(files[0].stat().st_size), hashlib.sha256(files[0].read_bytes()).hexdigest()]
    if fields[7:] != expected:
        raise MirrorError('Wrong Android payload')
    release = github_release(tag, {'Accept': 'application/vnd.github+json'})
    if release['draft'] or release['tag_name'] != tag:
        raise MirrorError('Expected a published matching release')
    current = release['assets']
    if any(b == base and n >= seq for b, n in android_groups(current)):
        raise MirrorError('Sequence already published or superseded')
    validate_assets(current + additions, require_setup=True)
    subprocess.run(['gh', 'release', 'upload', tag, '--repo', GITHUB_REPO, *map(str, files)], check=True)


class MirrorError(Exception):
    pass


class SafeRedirectHandler(urllib.request.HTTPRedirectHandler):
    def redirect_request(self, req, fp, code, msg, headers, newurl):
        redirected = super().redirect_request(req, fp, code, msg, headers, newurl)
        if redirected and urllib.parse.urlsplit(req.full_url).netloc != urllib.parse.urlsplit(newurl).netloc:
            # GitHub's authenticated asset endpoint redirects to a signed CDN URL.
            # Do not forward the repository token (or cookies) to that other host.
            redirected.remove_header('Authorization')
            redirected.remove_header('Cookie')
        return redirected


def request(url, data=None, headers=None):
    try:
        with urllib.request.build_opener(SafeRedirectHandler()).open(urllib.request.Request(url, data=data, headers=headers or {}), timeout=300) as response:
            return response.read()
    except urllib.error.HTTPError as error:
        # Do not print request URLs/bodies: Gitee query/form parameters contain a secret.
        raise MirrorError(f'HTTP {error.code}; credentials and response body omitted') from None
    except (urllib.error.URLError, TimeoutError):
        raise MirrorError('Network request failed; details omitted') from None


class Gitee:
    def __init__(self, token):
        self.token = token
        self.base = f'https://gitee.com/api/v5/repos/{GITEE_REPO}'

    def call(self, path, method='GET', fields=None, file=None):
        fields = dict(fields or {}, access_token=self.token)
        headers = {}
        url = self.base + path
        data = None
        if method == 'GET':
            url += '?' + urllib.parse.urlencode(fields)
        elif file is None:
            data = urllib.parse.urlencode(fields).encode()
            headers['Content-Type'] = 'application/x-www-form-urlencoded'
        else:
            boundary = 'bjtu-' + os.urandom(16).hex()
            chunks = []
            for key, value in fields.items():
                chunks.append(f'--{boundary}\r\nContent-Disposition: form-data; name="{key}"\r\n\r\n{value}\r\n'.encode())
            chunks += [f'--{boundary}\r\nContent-Disposition: form-data; name="file"; filename="{file.name}"\r\nContent-Type: application/octet-stream\r\n\r\n'.encode(), file.read_bytes(), f'\r\n--{boundary}--\r\n'.encode()]
            data = b''.join(chunks)
            headers['Content-Type'] = f'multipart/form-data; boundary={boundary}'
        req = urllib.request.Request(url, data=data, headers=headers, method=method)
        try:
            # Cross-border uploads of an 86 MB installer took longer than five minutes
            # in the real Actions runner. Metadata requests retain the shorter bound.
            with urllib.request.urlopen(req, timeout=1200 if file is not None else 300) as response:
                return json.load(response)
        except urllib.error.HTTPError as error:
            raise MirrorError(f'Gitee {method} failed: HTTP {error.code}; response omitted') from None
        except (urllib.error.URLError, TimeoutError):
            raise MirrorError('Gitee request failed; details omitted') from None

    def pages(self, path):
        result = []
        for page in range(1, 1001):
            batch = self.call(path, fields={'page': page, 'per_page': 100})
            if not isinstance(batch, list):
                raise MirrorError('Unexpected Gitee list response')
            result.extend(batch)
            if len(batch) < 100:
                return result
        raise MirrorError('Pagination exceeded safety limit')


def validate_assets(assets, *, require_setup=False):
    names = [a['name'] for a in assets]
    if any(not re.fullmatch(r'[A-Za-z0-9._-]+', n) for n in names):
        raise MirrorError('Unsafe asset filename')
    installers = [n for n in names if Path(n).suffix in EXTENSIONS]
    if len(installers) != 3 or {Path(n).suffix for n in installers} != EXTENSIONS:
        raise MirrorError('Expected one APK, IPA and DMG')
    # A historical release may be mirrored again, but new releases are EXE-only.
    setups = [n for n in names if WINDOWS_SETUP_NAME.fullmatch(n)]
    legacy = [n for n in names if n.endswith('.msi')]
    patches = [n for n in names if WINDOWS_PATCH_NAME.fullmatch(n)]
    if len(setups) + len(legacy) != 1 or (require_setup and not setups):
        raise MirrorError('Expected exactly one Windows installer (*-Setup.exe for new releases)')
    android_count = sum(len(group) for group in android_groups(assets).values())
    if len(patches) > 1 or len(names) != 4 + len(patches) + android_count:
        raise MirrorError('Only one optional Windows hotpatch is allowed')
    if any(not 0 < a['size'] <= MAX_FILE for a in assets):
        raise MirrorError('An installer exceeds the conservative Gitee 100 MB limit')


def prepare_release(directory, notes):
    files = [f for f in directory.iterdir() if f.is_file()]
    validate_assets([dict(name=f.name, size=f.stat().st_size) for f in files], require_setup=True)
    setup = next(f.name for f in files if f.name.endswith('-Setup.exe'))
    notice = (
        f'**Windows 旧版首次升级请运行 {setup}，请勿先卸载旧版。**\n\n'
        '在旧版更新窗口选择「前往发布页」，下载上面的 EXE。若只看到「开始更新」或未检测到新版本，'
        '请从设置 → 项目仓库进入 GitHub 或 Gitee 的发行版页面。迁移完成后可继续在应用内更新。'
    )
    notes.write_text(notice + '\n\n' + notes.read_text(encoding='utf-8'), encoding='utf-8')


def check_budget(existing_bytes, missing_assets):
    if existing_bytes + sum(a['size'] for a in missing_assets) > RELEASE_BUDGET:
        raise MirrorError('Release attachment budget exceeded. Review old versions manually; nothing was deleted')


def anonymous_verify(url, expected):
    # Use a fresh urllib opener, no cookies, Authorization or Gitee access_token.
    actual = request(url)
    if len(actual) != expected.stat().st_size or hashlib.sha256(actual).digest() != hashlib.sha256(expected.read_bytes()).digest():
        raise MirrorError('Anonymous download differs from GitHub asset (or returned a login/error page)')


def sync_tag(tag, target_tag=None):
    # Push only this tag; never force/mirror or rewrite main. Existing conflicting tags fail.
    with tempfile.TemporaryDirectory() as temp:
        askpass = Path(temp) / 'askpass'
        askpass.write_text('#!/bin/sh\ncase "$1" in *Username*) printf "%s" "$GITEE_USERNAME";; *) printf "%s" "$GITEE_TOKEN";; esac\n')
        askpass.chmod(0o700)
        env = dict(os.environ, GITEE_USERNAME=os.environ.get('GITEE_USERNAME') or GITEE_REPO.split('/')[0], GIT_ASKPASS=str(askpass), GIT_TERMINAL_PROMPT='0')
        result = subprocess.run(['git', 'push', f'https://gitee.com/{GITEE_REPO}.git', f'refs/tags/{tag}:refs/tags/{target_tag or tag}'], env=env, capture_output=True)
        if result.returncode:
            raise MirrorError('Tag sync failed; check token permissions, repository quota and conflicting tags. No force push performed')


def github_release(tag, headers):
    if tag != TEST_SOURCE_TAG:
        return json.loads(request(f'https://api.github.com/repos/{GITHUB_REPO}/releases/tags/{tag}', headers=headers))
    # The by-tag API excludes drafts even for an authenticated repository owner.
    # Only this authorized disposable test uses the authenticated release list.
    for page in range(1, 101):
        releases = json.loads(request(f'https://api.github.com/repos/{GITHUB_REPO}/releases?per_page=100&page={page}', headers=headers))
        for release in releases:
            if release['tag_name'] == tag:
                return release
        if len(releases) < 100:
            break
    raise MirrorError('Authorized test draft not found; its job requires contents:write to see drafts')


def main(promote_test=False):
    token = os.environ.get('GITEE_TOKEN', '')
    if not token:
        raise MirrorError('Configure GitHub Actions secret GITEE_TOKEN (projects scope)')
    tag = os.environ['RELEASE_TAG']
    if not re.fullmatch(r'v[A-Za-z0-9._-]+', tag) or any(x in tag.lower() for x in ('alpha', 'beta')):
        raise MirrorError('Only existing production/emergency v* releases may be mirrored')
    gh_headers = {'Accept': 'application/vnd.github+json', 'Authorization': 'Bearer ' + os.environ['GH_TOKEN']}
    print(f'Read GitHub release metadata: {tag}', flush=True)
    release = github_release(tag, gh_headers)
    if (release['draft'] and tag != TEST_SOURCE_TAG) or release['tag_name'] != tag:
        raise MirrorError('GitHub release is unpublished or tag mismatched')
    if promote_test and tag != TEST_SOURCE_TAG:
        raise MirrorError('Retagging is restricted to the authorized disposable Gitee test release')
    target_tag = TEST_TARGET_TAG if promote_test else tag
    assets = release['assets']
    validate_assets(assets)
    api = Gitee(token)
    print('Read Gitee release inventory', flush=True)
    releases = api.pages('/releases')
    existing = next((r for r in releases if r['tag_name'] == tag), None)
    if promote_test:
        target = next((r for r in releases if r['tag_name'] == target_tag), None)
        if existing:
            if READY not in existing.get('body', ''):
                raise MirrorError('The original Gitee test mirror must be complete before retagging')
            if target and target['id'] != existing['id']:
                raise MirrorError('Target Gitee test tag belongs to another release; nothing overwritten')
        elif target and TEST_MARKER in target.get('body', '') and TEST_SOURCE_TAG in target.get('body', ''):
            # A previous PATCH can succeed before a network interruption. Resume its verification.
            existing = target
        else:
            raise MirrorError('The original complete Gitee test mirror was not found')
    all_files = {r['id']: api.pages(f"/releases/{r['id']}/attach_files") for r in releases}
    files = all_files.get(existing['id'], []) if existing else []
    missing = [a for a in assets if not any(f['name'] == a['name'] for f in files)]
    check_budget(sum(f['size'] for fs in all_files.values() for f in fs), missing)
    print(f'Capacity preflight: {sum(f["size"] for fs in all_files.values() for f in fs)} existing release bytes; no automatic cleanup')
    print('Retention review (oldest first; advisory only):', ', '.join(r['tag_name'] for r in sorted(releases, key=lambda r: r.get('created_at', ''))[:-5]) or 'none')
    with tempfile.TemporaryDirectory() as temp:
        paths = []
        for asset in assets:
            print(f'Download original installer: {asset["name"]}', flush=True)
            path = Path(temp) / asset['name']
            if release['draft']:
                asset_url = asset.get('url', '')
                if not asset_url.startswith(f'https://api.github.com/repos/{GITHUB_REPO}/releases/assets/'):
                    raise MirrorError('Draft test asset must use its authenticated GitHub API URL')
                download_headers = dict(gh_headers, Accept='application/octet-stream')
                path.write_bytes(request(asset_url, headers=download_headers))
            else:
                path.write_bytes(request(asset['browser_download_url']))
            if path.stat().st_size != asset['size']:
                raise MirrorError('GitHub asset size mismatch')
            paths.append(path)
        print(f'Sync release tag: {target_tag}', flush=True)
        sync_tag(tag, target_tag)
        fields = {'tag_name': target_tag, 'name': release['name'] or tag, 'body': (release['body'] or '').replace(READY, ''), 'prerelease': str(release['prerelease']).lower()}
        if tag == TEST_SOURCE_TAG:
            fields['body'] = fields['body'].replace(TEST_MARKER, '').rstrip() + '\n\n' + TEST_MARKER
        if promote_test:
            fields['name'] = '2.0.0 测试版 · Gitee 更新链路验证（安装包实际 1.8.6）'
        if existing:
            api.call(f"/releases/{existing['id']}", 'PATCH', fields)
        else:
            existing = api.call('/releases', 'POST', dict(fields, target_commitish=target_tag))
        rid = existing['id']
        for path in paths:
            if not any(f['name'] == path.name for f in files):
                print(f'Upload Gitee installer: {path.name}', flush=True)
                api.call(f'/releases/{rid}/attach_files', 'POST', file=path)
            url = f'https://gitee.com/{GITEE_REPO}/releases/download/{target_tag}/{path.name}'
            anonymous_verify(url, path)
            print(f'Anonymous SHA-256 verified: {path.name}')
        # Publish completion marker last. Partial uploads never become app update candidates.
        api.call(f'/releases/{rid}', 'PATCH', dict(fields, body=fields['body'] + '\n\n' + READY))
        print(f'Mirror ready: {target_tag}')


if __name__ == '__main__':
    try:
        import sys
        if len(sys.argv) == 4 and sys.argv[1] == '--prepare-release':
            prepare_release(Path(sys.argv[2]), Path(sys.argv[3]))
        elif len(sys.argv) == 3 and sys.argv[1] == '--append-android':
            append_android(Path(sys.argv[2]))
        elif len(sys.argv) == 1:
            main(promote_test=os.environ.get('PROMOTE_GITEE_TEST', 'false') == 'true')
        else:
            raise MirrorError('Unexpected arguments')
    except MirrorError as error:
        print(f'::error::{error}')
        raise SystemExit(1)
