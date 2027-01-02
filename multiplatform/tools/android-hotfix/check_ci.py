"""Reject changes outside the two rule files before signing the isolated example."""
import subprocess

from check_base import validate_diff

if __name__ == "__main__":
    changed = subprocess.check_output(["git", "diff", "--name-only", "--no-renames", "-z", "HEAD"])
    validate_diff(changed.decode().strip("\0").split("\0"))
