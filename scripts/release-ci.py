#!/usr/bin/env python3
"""Check or dispatch the exact-commit release verification workflows."""
import argparse
import json
import os
import subprocess
import time

WORKFLOWS = ("ci.yml", "consumer.yml", "compatibility.yml", "codeql.yml", "release-check.yml")


def gh(*args):
    return subprocess.check_output(["gh", *args], text=True)


def runs(repo, workflow, sha, branch):
    path = f"repos/{repo}/actions/workflows/{workflow}/runs"
    result = json.loads(gh("api", "-X", "GET", path, "-f", f"head_sha={sha}",
                           "-f", f"branch={branch}", "-f", "per_page=100"))
    return sorted((r for r in result["workflow_runs"]
                   if r["head_sha"] == sha and r["head_branch"] == branch
                   and r["event"] in ("push", "workflow_dispatch")),
                  key=lambda r: r["id"], reverse=True)


def latest_green(repo, sha, branch):
    for workflow in WORKFLOWS:
        candidates = runs(repo, workflow, sha, branch)
        if not candidates or candidates[0]["status"] != "completed" or candidates[0]["conclusion"] != "success":
            raise ValueError(f"{workflow}: latest push/dispatch run is not successful for {sha} on {branch}")
        print(f"{workflow}: {candidates[0]['html_url']}", flush=True)


def dispatch_only(repo, sha, branch):
    """Submit every workflow without polling its status or conclusion."""
    failures = []
    for workflow in WORKFLOWS:
        try:
            gh("workflow", "run", workflow, "--repo", repo, "--ref", branch)
            print(f"Dispatched {workflow} on {branch} (requested {sha})", flush=True)
        except subprocess.CalledProcessError:
            failures.append(workflow)
            print(f"Failed to dispatch {workflow} on {branch}", flush=True)
    if failures:
        raise RuntimeError("Workflow dispatch failed: " + ", ".join(failures))


def dispatch_and_wait(repo, sha, branch, timeout):
    previous = {w: {r["id"] for r in runs(repo, w, sha, branch)} for w in WORKFLOWS}
    dispatch_only(repo, sha, branch)
    deadline = time.monotonic() + timeout
    completed = set()
    observed = {}
    while time.monotonic() < deadline:
        for workflow in WORKFLOWS:
            if workflow in completed:
                continue
            candidates = [r for r in runs(repo, workflow, sha, branch)
                          if r["event"] == "workflow_dispatch" and r["id"] not in previous[workflow]]
            if not candidates:
                continue
            # Only trust newly dispatched runs on the immutable candidate SHA.
            run = candidates[0]
            if observed.get(workflow) != run["id"]:
                observed[workflow] = run["id"]
                print(f"{workflow}: {run['html_url']}", flush=True)
            if run["status"] == "completed":
                if run["conclusion"] != "success":
                    raise ValueError(f"{workflow}: {run['conclusion']} ({run['html_url']})")
                completed.add(workflow)
        if len(completed) == len(WORKFLOWS):
            latest_green(repo, sha, branch)
            return
        time.sleep(20)
    raise TimeoutError("Candidate verification timed out; inspect the dispatched workflows before resuming")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("command", choices=["check", "dispatch", "dispatch-only"])
    parser.add_argument("--sha", required=True)
    parser.add_argument("--branch", required=True)
    parser.add_argument("--timeout", type=int, default=5400)
    args = parser.parse_args()
    repo = os.environ["GITHUB_REPOSITORY"]
    if args.command == "check":
        latest_green(repo, args.sha, args.branch)
    elif args.command == "dispatch-only":
        dispatch_only(repo, args.sha, args.branch)
    else:
        dispatch_and_wait(repo, args.sha, args.branch, args.timeout)


if __name__ == "__main__":
    main()
