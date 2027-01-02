"""Validate the provenance and complete source delta before exposing signing credentials."""
import json
import os
import re
import subprocess

from generate import ACADEMIC_FILE, RULE_FILE, require


def validate_run(run, repository, run_id):
    require(str(run["id"]) == run_id and run["repository"]["full_name"] == repository and
            run["head_repository"]["full_name"] == repository and run["conclusion"] == "success" and
            run["path"] == ".github/workflows/kmp-package.yml" and
            run["event"] in {"workflow_dispatch", "push"}, "Not a successful KMP package in this repository")
    require(re.fullmatch("[a-f0-9]{40}", run["head_sha"]), "Invalid revision")


def validate_diff(names):
    rules = {RULE_FILE.as_posix(), ACADEMIC_FILE.as_posix()}
    require(rules.intersection(names) and set(names) <= rules | {"memory.md", "history_full.md"},
            "No rule change or changes outside the two rule files. Build a full APK instead.")


if __name__ == "__main__":
    run_id = os.environ["BASE_RUN"]
    require(re.fullmatch("[1-9][0-9]*", run_id), "Invalid base run ID")
    repo = os.environ["GITHUB_REPOSITORY"]
    run = json.loads(subprocess.check_output(["gh", "api", f"repos/{repo}/actions/runs/{run_id}"]))
    validate_run(run, repo, run_id)
    base = run["head_sha"]
    subprocess.run(["git", "merge-base", "--is-ancestor", base, "HEAD"], check=True)
    changes = subprocess.check_output(["git", "diff", "--no-renames", "--name-only", "-z", base, "HEAD"])
    if os.environ.get("REVOKE") != "true":
        validate_diff(changes.decode().strip("\0").split("\0"))
    with open(os.environ["GITHUB_ENV"], "a", encoding="utf8") as env:
        print(f"BASE_ATTEMPT={int(run['run_attempt'])}", file=env)
        print(f"BASE_SHA={base}", file=env)
        print(f"EXPECTED_BUILD={int(run['run_number'])}.{int(run['run_attempt'])}", file=env)
    print("Approved rule change against", base)
