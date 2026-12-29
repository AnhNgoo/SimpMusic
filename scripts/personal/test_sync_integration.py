import subprocess
import os
from unittest.mock import patch
import tempfile
import unittest
from pathlib import Path
from sync_integration import sync_one, SyncError

def git(path,*args):
    return subprocess.check_output(["git","-C",str(path),*args],text=True,stderr=subprocess.PIPE).strip()

class SyncTest(unittest.TestCase):
    def setUp(self):
        self.tmp=tempfile.TemporaryDirectory()
        t=Path(self.tmp.name)
        self.up=t/"upstream"
        self.up.mkdir()
        git(self.up,"init","-b","dev")
        git(self.up,"config","user.email","test@example.invalid")
        git(self.up,"config","user.name","Test")
        (self.up/"source").write_text("base")
        git(self.up,"add","source")
        git(self.up,"commit","-m","baseline")
        self.origin=t/"origin.git"
        git(t,"clone","--bare",str(self.up),str(self.origin))
        self.work=t/"work"
        git(t,"clone",str(self.origin),str(self.work))
        git(self.work,"config","user.email","test@example.invalid")
        git(self.work,"config","user.name","Test")
        git(self.work,"switch","-c","personal/integration")
        git(self.work,"push","-u","origin","personal/integration")
        git(self.work,"remote","add","upstream",str(self.up))

    def tearDown(self):
        self.tmp.cleanup()

    def test_sync_includes_upstream_commit(self):
        (self.up/"new").write_text("upstream")
        git(self.up,"add","new")
        git(self.up,"commit","-m","new feature")
        commit=git(self.up,"rev-parse","HEAD")
        result=sync_one(self.work,"dev",push=True)
        self.assertEqual(git(self.work,"rev-parse","HEAD"),result)
        git(self.work,"merge-base","--is-ancestor",commit,result)
        self.assertEqual(git(self.origin,"rev-parse","personal/integration"),result)

    def test_dirty_worktree_not_changed(self):
        (self.work/"source").write_text("local edit")
        before=git(self.work,"rev-parse","HEAD")
        with self.assertRaises(SyncError):
            sync_one(self.work,"dev",push=True)
        self.assertEqual(git(self.work,"rev-parse","HEAD"),before)
        self.assertEqual((self.work/"source").read_text(),"local edit")

    def test_conflict_aborts_without_push(self):
        (self.work/"source").write_text("personal")
        git(self.work,"commit","-am","personal")
        git(self.work,"push")
        before=git(self.work,"rev-parse","HEAD")
        (self.up/"source").write_text("upstream")
        git(self.up,"commit","-am","upstream")
        with self.assertRaises(SyncError):
            sync_one(self.work,"dev",push=True)
        self.assertEqual(git(self.work,"rev-parse","HEAD"),before)
        self.assertEqual(git(self.work,"status","--porcelain"),"")
        self.assertEqual(git(self.origin,"rev-parse","personal/integration"),before)

    def test_sync_checkout_updates_pinned_submodule(self):
        module=Path(self.tmp.name)/"module"
        module.mkdir()
        git(module,"init","-b","dev")
        git(module,"config","user.email","test@example.invalid")
        git(module,"config","user.name","Test")
        (module/"version").write_text("one")
        git(module,"add","version")
        git(module,"commit","-m","module v1")
        git(self.up,"-c","protocol.file.allow=always","submodule","add",str(module),"core")
        git(self.up,"commit","-am","add core")
        with patch.dict(os.environ, {"GIT_ALLOW_PROTOCOL":"file"}):
            sync_one(self.work,"dev",push=True)
        (module/"version").write_text("two")
        git(module,"commit","-am","module v2")
        git(self.up/"core","pull","--ff-only")
        git(self.up,"commit","-am","bump core")
        with patch.dict(os.environ, {"GIT_ALLOW_PROTOCOL":"file"}):
            sync_one(self.work,"dev",push=True)
        self.assertEqual((self.work/"core"/"version").read_text(),"two")
        self.assertEqual(git(self.work,"status","--porcelain","--ignore-submodules=none"),"")
