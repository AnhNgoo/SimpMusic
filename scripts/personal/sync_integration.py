"""Fetch and integrate upstream in clean dedicated personal branches. Never promotes stable."""
import argparse
from pathlib import Path
import subprocess

BRANCH="personal/integration"

class SyncError(RuntimeError):
    pass

def git(repo: Path,*args: str) -> str:
    p=subprocess.run(["git","-C",str(repo),*args],text=True,capture_output=True)
    if p.returncode:
        raise SyncError(f"git {args[0]} failed: {p.stderr.strip() or p.stdout.strip()}")
    return p.stdout.strip()

def sync_one(repo: Path, upstream_branch: str, *, push: bool=False) -> str:
    if upstream_branch not in ("dev","multiplatform"):
        raise SyncError("Unexpected upstream branch")
    if git(repo,"branch","--show-current")!=BRANCH:
        raise SyncError("Use a dedicated personal/integration checkout")
    if git(repo,"status","--porcelain","--ignore-submodules=none"):
        raise SyncError("Working tree is not clean")
    git(repo,"fetch","origin",f"+refs/heads/{BRANCH}:refs/remotes/origin/{BRANCH}")
    git(repo,"merge","--ff-only",f"refs/remotes/origin/{BRANCH}")
    if git(repo,"rev-parse","HEAD")!=git(repo,"rev-parse",f"refs/remotes/origin/{BRANCH}"):
        raise SyncError("Local branch is ahead; review or push it manually first")
    git(repo,"fetch","upstream",f"+refs/heads/{upstream_branch}:refs/remotes/upstream/{upstream_branch}")
    try:
        git(repo,"merge","--no-edit",f"refs/remotes/upstream/{upstream_branch}")
    except SyncError:
        result=subprocess.run(["git","-C",str(repo),"rev-parse","-q","--verify","MERGE_HEAD"],capture_output=True)
        if result.returncode==0:
            git(repo,"merge","--abort")
        raise
    # Pinned submodule updates are part of the integration snapshot. Never build
    # or push an app checkout with an outdated submodule working tree.
    git(repo,"submodule","sync","--recursive")
    git(repo,"submodule","update","--init","--recursive","--checkout")
    if git(repo,"status","--porcelain","--ignore-submodules=none"):
        raise SyncError("Integration is not clean after submodule update")
    if push:
        git(repo,"push","origin",f"HEAD:refs/heads/{BRANCH}")
    return git(repo,"rev-parse","HEAD")

def _check_remote(repo: Path, name: str, owner: str, project: str) -> None:
    url=git(repo,"remote","get-url",name)
    allowed={f"https://github.com/{owner}/{project}",f"https://github.com/{owner}/{project}.git",f"git@github.com:{owner}/{project}.git"}
    if url not in allowed:
        raise SyncError(f"Unexpected {name} URL in {repo}; configure the intended fork/upstream")

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument("--app",type=Path,required=True)
    p.add_argument("--core",type=Path,required=True)
    p.add_argument("--push",action="store_true",help="Push conflict-free updates to integration only")
    a=p.parse_args()
    for path, project in [(a.app,"SimpMusic"),(a.core,"core")]:
        _check_remote(path,"origin","AnhNgoo",project)
        _check_remote(path,"upstream","maxrave-dev",project)
    if a.app.resolve()==a.core.resolve():
        raise SyncError("Use distinct app and core checkouts")
    print("Core:",sync_one(a.core,"multiplatform",push=a.push))
    print("App:",sync_one(a.app,"dev",push=a.push))

if __name__=="__main__":
    main()
