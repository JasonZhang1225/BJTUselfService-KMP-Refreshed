import importlib.util
import contextlib
import io
import json
from pathlib import Path
import tempfile
import unittest
from unittest.mock import patch

spec = importlib.util.spec_from_file_location('mirror', Path(__file__).parents[1] / 'mirror-gitee-release.py')
m = importlib.util.module_from_spec(spec)
spec.loader.exec_module(m)


class MirrorTest(unittest.TestCase):
    def assets(self, with_patch=False):
        assets = [dict(name='app' + ext, size=42) for ext in ['.apk', '.ipa', '.dmg', '.msi']]
        if with_patch:
            assets.append(dict(name='BJTUselfServiceKMP-2.0.5-KMP-build51-win-patch.zip', size=42))
        return assets

    def test_android_sequences_and_signed_withdrawals(self):
        def entry(suffix):
            return dict(name="android-bjtu_50_123_1-" + suffix, size=333)

        pair = [entry("1.patch"), entry("1.patch.manifest")]
        m.validate_assets(self.assets(True) + pair + [entry("2.revoke")])
        for invalid in [pair[:1], pair[1:], pair * 2, pair + [entry("1.revoke")],
                        [entry("0.revoke")], [entry("1.patch.exe")], [dict(entry("1.revoke"), size=4097)],
                        [dict(name="android-bjtu_50_123_1_series-3.revoke", size=20)]]:
            with self.subTest(invalid=invalid), self.assertRaises(m.MirrorError):
                m.validate_assets(self.assets() + invalid)

    def test_only_appends_new_matching_android_sequence(self):
        for tag in ("v2.0.6", "v2.0.5Hotfix1"):
            with self.subTest(tag=tag):
                self.check_android_sequence(tag)

    def check_android_sequence(self, tag):
        base = "bjtu_50_123_1"
        name = f"android-{base}-3.revoke"
        assets = self.assets()[:3] + [dict(name='app-Setup.exe', size=1)]
        release = dict(tag_name=tag, draft=False, assets=assets)
        with tempfile.TemporaryDirectory() as temp, patch.object(m, 'github_release', return_value=release), \
                patch.dict(m.os.environ, RELEASE_TAG=tag, GITHUB_RUN_NUMBER='3'), patch.object(m.subprocess, 'run') as upload:
            directory = Path(temp)
            row = f"{base}|team.bjtuss.bjtuselfservice.kmp|50|{tag}|{name}|{'0'*64}|3|0|revoke"
            (directory / name).write_text(row.replace(tag, 'v2.0.7') + '\nexample')
            with self.assertRaises(m.MirrorError):
                m.append_android(directory)
            upload.assert_not_called()
            (directory / name).write_text(row + '\nexample')
            m.append_android(directory)
            self.assertNotIn('--clobber', upload.call_args.args[0])
            assets.append(dict(name=name, size=10))
            with self.assertRaises(m.MirrorError):
                m.append_android(directory)
            self.assertEqual(1, upload.call_count)

    def test_setup_replaces_msi_and_preserves_historical_mirrors(self):
        setup = dict(name='app-Setup.exe', size=42)
        for patch_enabled in (False, True):
            assets = self.assets(with_patch=patch_enabled)
            m.validate_assets(assets)
            with self.assertRaises(m.MirrorError):
                m.validate_assets(assets + [setup])
            assets = [a for a in assets if not a['name'].endswith('.msi')]
            m.validate_assets(assets + [setup], require_setup=True)
            for extra in ([], [setup, setup], [dict(setup, name='other.exe')],
                          [dict(setup, size=m.MAX_FILE + 1)]):
                with self.assertRaises(m.MirrorError):
                    m.validate_assets(assets + extra, require_setup=True)

    def test_setup_and_patch_must_both_verify_before_ready(self):
        for corrupt in (False, True):
            calls, _, error = self.run_mirror(with_patch=True, with_setup=True, fail_download=corrupt,
                                              fail_suffix='-Setup.exe')
            self.assertEqual(5, sum(path.endswith('/attach_files') for _, path, _ in calls))
            self.assertEqual(corrupt, isinstance(error, m.MirrorError))
            self.assertEqual(not corrupt, m.READY in calls[-1][2].get('body', '') if calls[-1][2] else False)

    def test_preflight_keeps_notes_and_patch_marker(self):
        with tempfile.TemporaryDirectory() as temp:
            dist = Path(temp) / 'dist'
            dist.mkdir()
            notes = Path(temp) / 'notes.md'
            original = 'Original notes\n<!-- bjtu-win-hotpatch:v1 build=51 runtime=test -->'
            notes.write_text(original, encoding='utf-8')
            for asset in self.assets(with_patch=True):
                (dist / asset['name']).write_bytes(b'x')
            with self.assertRaises(m.MirrorError):
                m.prepare_release(dist, notes)
            (dist / 'app.msi').unlink()
            (dist / 'app-Setup.exe').write_bytes(b'x')
            m.prepare_release(dist, notes)
            result = notes.read_text(encoding='utf-8')
            self.assertIn('app-Setup.exe', result.splitlines()[0])
            self.assertTrue(result.endswith(original))

    def test_four_platforms_required_before_mutation(self):
        m.validate_assets(self.assets())
        for assets in [self.assets()[:3], self.assets() + [dict(name='extra.apk', size=1)]]:
            with self.assertRaises(m.MirrorError):
                m.validate_assets(assets)

    def test_optional_win_patch_may_appear_once_or_not_at_all(self):
        m.validate_assets(self.assets())
        m.validate_assets(self.assets(with_patch=True))
        with_patch = self.assets(with_patch=True)
        for missing in range(4):
            assets = [a for index, a in enumerate(with_patch) if index != missing]
            with self.subTest(missing=with_patch[missing]['name']), self.assertRaises(m.MirrorError):
                m.validate_assets(assets)

    def test_two_optional_win_patches_are_rejected(self):
        distinct = self.assets(with_patch=True) + [dict(name='another-win-patch.zip', size=42)]
        duplicate = self.assets(with_patch=True)
        duplicate.append(dict(duplicate[-1]))
        for assets in [distinct, duplicate]:
            with self.assertRaises(m.MirrorError):
                m.validate_assets(assets)

    def test_misnamed_or_unsafe_win_patch_assets_are_rejected(self):
        for name in ['app-win-patch.ZIP', 'app-windows-patch.zip', 'app-win-patch.zip.exe',
                     'app-win-patch.zip.zip', 'app-patch.zip', 'win-patch.zip', '-win-patch.zip',
                     '../app-win-patch.zip', 'app win-patch.zip']:
            with self.subTest(name=name), self.assertRaises(m.MirrorError):
                m.validate_assets(self.assets() + [dict(name=name, size=42)])

    def test_unknown_assets_are_rejected(self):
        for name in ['notes.txt', 'checksums.sha256', 'extra.exe', 'extra.zip', 'extra.dmg.bak']:
            with self.subTest(name=name), self.assertRaises(m.MirrorError):
                m.validate_assets(self.assets(with_patch=True) + [dict(name=name, size=1)])

    def test_duplicate_platform_installers_are_rejected(self):
        for index, extension in enumerate(['.apk', '.ipa', '.dmg', '.msi']):
            assets = self.assets(with_patch=True)
            for duplicate in [dict(name='copy' + extension, size=1), dict(assets[index])]:
                with self.subTest(extension=extension, duplicate=duplicate['name']), self.assertRaises(m.MirrorError):
                    m.validate_assets(assets + [duplicate])

    def test_optional_patch_obeys_size_limit_and_counts_toward_budget(self):
        for size in [0, m.MAX_FILE + 1]:
            assets = self.assets(with_patch=True)
            assets[-1]['size'] = size
            with self.subTest(size=size), self.assertRaises(m.MirrorError):
                m.validate_assets(assets)
        for with_patch in [False, True]:
            assets = self.assets(with_patch=with_patch)
            assets[-1]['size'] = m.MAX_FILE
            m.validate_assets(assets)
        patch = self.assets(with_patch=True)[-1]
        m.check_budget(m.RELEASE_BUDGET - patch['size'], [patch])
        with self.assertRaises(m.MirrorError):
            m.check_budget(m.RELEASE_BUDGET - patch['size'] + 1, [patch])

    def test_size_and_path_limits(self):
        for name, size in [('../app.apk', 1), ('app.apk', m.MAX_FILE + 1), ('app.apk', 0)]:
            assets = self.assets()
            assets[0] = dict(name=name, size=size)
            with self.assertRaises(m.MirrorError):
                m.validate_assets(assets)

    def test_quota_does_not_delete(self):
        m.check_budget(10, self.assets())
        with self.assertRaises(m.MirrorError):
            m.check_budget(m.RELEASE_BUDGET, self.assets())

    def test_anonymous_download_checks_content_not_just_status(self):
        with tempfile.TemporaryDirectory() as temp:
            path = Path(temp) / 'app.apk'
            path.write_bytes(b'installer')
            with patch.object(m, 'request', return_value=b'installer'):
                m.anonymous_verify('https://gitee.com/download', path)
            for body in [b'<html>login</html>', b'corrupted']:
                with patch.object(m, 'request', return_value=body), self.assertRaises(m.MirrorError):
                    m.anonymous_verify('https://gitee.com/download', path)

    def run_mirror(self, existing=False, fail_download=False, oversized=False, draft=False, tag="v9.0.0-KMP", promote=False, ready=True, already_promoted=False, with_patch=False, fail_suffix='.msi', with_setup=False, android=False):
        assets = [dict(a, browser_download_url='https://github.com/' + a['name'], url=f'https://api.github.com/repos/{m.GITHUB_REPO}/releases/assets/{index}') for index, a in enumerate(self.assets(with_patch=with_patch))]
        if with_setup:
            assets = [a for a in assets if not a['name'].endswith('.msi')]
            assets.append(dict(name='app-Setup.exe', size=42, browser_download_url='https://github.com/app-Setup.exe'))
        if android:
            for suffix in ("1.patch", "1.patch.manifest", "2.revoke"):
                name = "android-bjtu_50_123_1-" + suffix
                assets.append(dict(name=name, size=42, browser_download_url="https://github.com/" + name))
        if oversized:
            assets[-1 if with_patch else 0]['size'] = m.MAX_FILE + 1
        release = dict(tag_name=tag, name='Release', body='Notes', prerelease=True, draft=draft, assets=assets)
        calls = []
        class Api:
            def pages(self, path):
                if path == '/releases':
                    return [dict(id=1, tag_name=m.TEST_TARGET_TAG if already_promoted else tag, created_at='2026-10-22', body=(m.READY if ready else '') + (m.TEST_MARKER + m.TEST_SOURCE_TAG if already_promoted else ''))] if existing else []
                return assets if existing else []
            def call(self, path, method='GET', fields=None, file=None):
                calls.append((method, path, fields))
                return {'id': 1}
        def download(url, **kwargs):
            if '/releases?per_page=' in url:
                return json.dumps([dict(release, tag_name='unrelated'), release]).encode()
            if '/releases/tags/' in url:
                return json.dumps(release).encode()
            if fail_download and 'gitee.com' in url and url.endswith(fail_suffix):
                return b'y' * 42
            return b'x' * 42
        with patch.dict(m.os.environ, {'GITEE_TOKEN': 'dummy', 'GH_TOKEN': 'dummy', 'RELEASE_TAG': tag}), \
                patch.object(m, 'Gitee', return_value=Api()), patch.object(m, 'request', side_effect=download), \
                patch.object(m, 'sync_tag') as push, contextlib.redirect_stdout(io.StringIO()):
            error = None
            try:
                m.main(promote_test=promote)
            except m.MirrorError as caught:
                error = caught
        return calls, push.call_count, error

    def test_android_mirror_verifies_all_files_before_ready(self):
        calls, _, error = self.run_mirror(with_setup=True, android=True)
        self.assertIsNone(error)
        self.assertEqual(7, sum(path.endswith('/attach_files') for _, path, _ in calls))
        self.assertTrue(calls[-1][2]['body'].endswith(m.READY))
        calls, _, error = self.run_mirror(android=True, fail_download=True, fail_suffix='.revoke')
        self.assertIsInstance(error, m.MirrorError)
        self.assertTrue(all(m.READY not in str(fields) for _, _, fields in calls))

    def test_marker_is_last_after_four_verified_uploads(self):
        calls, pushed, error = self.run_mirror()
        self.assertIsNone(error)
        self.assertEqual(1, pushed)
        self.assertEqual(4, sum(method == 'POST' and path.endswith('/attach_files') for method, path, _ in calls))
        self.assertTrue(calls[-1][2]['body'].endswith(m.READY))
        self.assertTrue(all(m.READY not in str(fields) for _, _, fields in calls[:-1]))

    def test_optional_patch_is_uploaded_and_verified_before_ready_marker(self):
        calls, pushed, error = self.run_mirror(with_patch=True)
        self.assertIsNone(error)
        self.assertEqual(1, pushed)
        self.assertEqual(5, sum(method == 'POST' and path.endswith('/attach_files') for method, path, _ in calls))
        self.assertTrue(calls[-1][2]['body'].endswith(m.READY))
        self.assertTrue(all(m.READY not in str(fields) for _, _, fields in calls[:-1]))

    def test_corrupt_optional_patch_never_marks_mirror_ready(self):
        calls, _, error = self.run_mirror(with_patch=True, fail_download=True, fail_suffix='-win-patch.zip')
        self.assertIsInstance(error, m.MirrorError)
        self.assertEqual(5, sum(method == 'POST' and path.endswith('/attach_files') for method, path, _ in calls))
        self.assertTrue(all(m.READY not in str(fields) for _, _, fields in calls))

    def test_oversized_optional_patch_fails_before_tag_or_release_mutation(self):
        calls, pushed, error = self.run_mirror(with_patch=True, oversized=True)
        self.assertIsInstance(error, m.MirrorError)
        self.assertEqual([], calls)
        self.assertEqual(0, pushed)

    def test_partial_failure_never_marks_complete(self):
        calls, _, error = self.run_mirror(fail_download=True)
        self.assertIsInstance(error, m.MirrorError)
        self.assertTrue(all(m.READY not in str(fields) for _, _, fields in calls))

    def test_retry_verifies_existing_files_without_upload_or_delete(self):
        calls, _, error = self.run_mirror(existing=True)
        self.assertIsNone(error)
        self.assertTrue(all(method == 'PATCH' for method, _, _ in calls))
        self.assertTrue(calls[-1][2]['body'].endswith(m.READY))

    def test_oversized_assets_fail_before_tag_or_release_mutation(self):
        calls, pushed, error = self.run_mirror(oversized=True)
        self.assertIsInstance(error, m.MirrorError)
        self.assertEqual([], calls)
        self.assertEqual(0, pushed)

    def test_regular_drafts_cannot_be_mirrored(self):
        calls, pushed, error = self.run_mirror(draft=True)
        self.assertIsInstance(error, m.MirrorError)
        self.assertEqual([], calls)
        self.assertEqual(0, pushed)

    def test_authorized_test_draft_downloads_through_authenticated_asset_api(self):
        calls, _, error = self.run_mirror(draft=True, tag=m.TEST_SOURCE_TAG)
        self.assertIsNone(error)
        self.assertTrue(calls[-1][2]['body'].endswith(m.READY))
        self.assertIn(m.TEST_MARKER, calls[-1][2]['body'])

    def test_test_promotion_requires_original_complete_mirror(self):
        for existing, ready in [(False, False), (True, False)]:
            calls, pushed, error = self.run_mirror(tag=m.TEST_SOURCE_TAG, draft=True, existing=existing, ready=ready, promote=True)
            self.assertIsInstance(error, m.MirrorError)
            self.assertEqual([], calls)
            self.assertEqual(0, pushed)

    def test_test_promotion_keeps_installers_and_updates_only_same_release(self):
        calls, _, error = self.run_mirror(tag=m.TEST_SOURCE_TAG, draft=True, existing=True, promote=True)
        self.assertIsNone(error)
        self.assertTrue(all(method == 'PATCH' for method, _, _ in calls))
        self.assertEqual(m.TEST_TARGET_TAG, calls[-1][2]['tag_name'])
        self.assertIn(m.TEST_MARKER, calls[-1][2]['body'])

    def test_promotion_retry_after_patch_succeeded_resumes_hash_verification(self):
        calls, _, error = self.run_mirror(tag=m.TEST_SOURCE_TAG, draft=True, existing=True, promote=True, ready=False, already_promoted=True)
        self.assertIsNone(error)
        self.assertEqual(m.TEST_TARGET_TAG, calls[-1][2]['tag_name'])
        self.assertTrue(calls[-1][2]['body'].endswith(m.READY))

    def test_arbitrary_releases_cannot_use_test_promotion(self):
        calls, pushed, error = self.run_mirror(existing=True, promote=True)
        self.assertIsInstance(error, m.MirrorError)
        self.assertEqual([], calls)
        self.assertEqual(0, pushed)

    def test_cdn_redirect_never_forwards_repository_token(self):
        original = m.urllib.request.Request('https://api.github.com/asset', headers={'Authorization': 'Bearer dummy', 'Cookie': 'dummy'})
        handler = m.SafeRedirectHandler()
        redirected = handler.redirect_request(original, None, 302, '', {}, 'https://release-assets.githubusercontent.com/file')
        self.assertIsNone(redirected.get_header('Authorization'))
        self.assertIsNone(redirected.get_header('Cookie'))
        same_host = handler.redirect_request(original, None, 302, '', {}, 'https://api.github.com/other')
        self.assertEqual('Bearer dummy', same_host.get_header('Authorization'))

    def test_draft_lookup_paginates_and_matches_exact_test_tag(self):
        target = dict(tag_name=m.TEST_SOURCE_TAG, draft=True)
        with patch.object(m, 'request', side_effect=[json.dumps([dict(tag_name='other')] * 100).encode(), json.dumps([target]).encode()]) as fetch:
            self.assertEqual(target, m.github_release(m.TEST_SOURCE_TAG, {}))
            self.assertIn('page=2', fetch.call_args.args[0])
        with patch.object(m, 'request', return_value=b'[]'), self.assertRaises(m.MirrorError):
            m.github_release(m.TEST_SOURCE_TAG, {})


if __name__ == '__main__':
    unittest.main()
