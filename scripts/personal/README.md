# Personal integration sync
Use a dedicated checkout of each fork on WSL, not a worktree containing PR work:
```sh
git clone --branch personal/integration --recurse-submodules https://github.com/AnhNgoo/SimpMusic.git personal-app
git clone --branch personal/integration https://github.com/AnhNgoo/core.git personal-core
git -C personal-app remote add upstream https://github.com/maxrave-dev/SimpMusic.git
git -C personal-core remote add upstream https://github.com/maxrave-dev/core.git
python3 personal-app/scripts/personal/sync_integration.py --app personal-app --core personal-core --push
```
Configure normal GitHub authentication without embedding credentials in the remote URL. The script never force-pushes or writes dev/stable. It fetches all upstream history, merges each upstream branch into the corresponding integration branch, and aborts on conflict. The two repositories are intentionally not a distributed transaction: a successful core push can precede an app merge conflict. The app's core submodule remains pinned to the upstream app's reviewed core commit; do not automatically point it at a moving branch. A successful sync includes a recursive checkout of the pinned submodules and requires the whole worktree to be clean before push. Verify the pinned SHA before building. If a previous sync stopped with a dirty checkout (including stale submodule), inspect it rather than discarding edits.

Use `--push` for scheduled integration synchronization; omitting it only changes the local integration branch. Review GitHub Actions output and PR diffs, and never automatically promote to stable or sign binaries just because fetch/merge succeeded. Scheduling with systemd/Windows startup and setting up a read-only key service must be done on the actual laptop. Keep all signing credentials out of CI and Git.

Unit tests: `python3 -m unittest discover -s scripts/personal -v`.
