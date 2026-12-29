"""Allocate build numbers on an independent, fast-forward-only Git branch."""
import argparse
import re
import subprocess
import time
import uuid

REF = "refs/heads/build-counter"
LIMIT = 2_100_000_000


def git(*args, data=None):
    return subprocess.run(["git", *args], input=data, text=True,
                          stdout=subprocess.PIPE, check=True).stdout.strip()


def allocate(count=1, claim=None):
    # A missing branch is an error. Never reset a deleted/unreachable counter.
    for attempt in range(8):
        remote = git("ls-remote", "--exit-code", "origin", REF).split()[0]
        git("fetch", "-q", "--no-tags", "--no-write-fetch-head", "origin", remote)
        state = git("show", f"{remote}:build.properties")
        match = re.fullmatch(r"LAST_BUILD_NUMBER=(\d+)\nRELEASE_FLOOR=(\d+)", state)
        if not match:
            raise ValueError("Invalid build-counter state")
        last, floor = map(int, match.groups())
        if not 41 <= floor <= last <= LIMIT:
            raise ValueError("Invalid build-counter range")
        if claim is None:
            if count < 1 or last + count > LIMIT:
                raise ValueError("Invalid reservation size")
            last += count
            action = f"reserve {last-count+1}..{last}"
        else:
            if not floor < claim <= last:
                raise ValueError("Unallocated or outdated release number")
            floor = claim
            action = f"release {claim}"
        blob = git("hash-object", "-w", "--stdin",
                   data=f"LAST_BUILD_NUMBER={last}\nRELEASE_FLOOR={floor}\n")
        tree = git("mktree", data=f"100644 blob {blob}\tbuild.properties\n")
        # Identical concurrent requests must never create the same object.
        commit = git("commit-tree", tree, "-p", remote, "-m",
                     f"{action} for {git('rev-parse', 'HEAD')} [{uuid.uuid4()}]")
        result = subprocess.run(["git", "push", "-q", "origin", f"{commit}:{REF}"])
        if not result.returncode:
            return floor if claim is not None else last
        if git("ls-remote", "--exit-code", "origin", REF).split()[0] == remote:
            raise RuntimeError("Cannot write build-counter")
        time.sleep(0.15 * (attempt + 1))
    raise RuntimeError("Counter busy, retry later")


if __name__ == "__main__":
    parser = argparse.ArgumentParser()
    group = parser.add_mutually_exclusive_group()
    group.add_argument("--count", type=int, default=1)
    group.add_argument("--claim-release", type=int)
    args = parser.parse_args()
    number = allocate(args.count, args.claim_release)
    print(number if args.count == 1 else f"{number-args.count+1}..{number}")
