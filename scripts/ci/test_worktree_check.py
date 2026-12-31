import contextlib
import io
from pathlib import Path
import re
import tempfile
import unittest

from worktree_check import check, docs_only, git, paths


class CollaborationTest(unittest.TestCase):
    def test_base_and_worktrees(self):
        with tempfile.TemporaryDirectory() as d, contextlib.redirect_stdout(io.StringIO()):
            a = Path(d) / "a"
            b = Path(d) / "b"
            a.mkdir()
            git(a, "init", "-q")
            git(a, "config", "user.name", "test")
            git(a, "config", "user.email", "test@example.invalid")
            git(a, "config", "commit.gpgsign", "false")
            (a / "原名.md").write_bytes(b"old")
            git(a, "add", "--", "原名.md")
            git(a, "commit", "-qm", "base")
            base = git(a, "rev-parse", "HEAD").strip()
            git(a, "worktree", "add", "-q", "--detach", str(b), base)
            git(a, "mv", "原名.md", "新 文件.md")
            git(a, "commit", "-qm", "rename")
            self.assertEqual(paths(a, base), {"原名.md", "新 文件.md"})
            (b / "other.md").write_bytes(b"new")
            self.assertEqual(check([a, b], base), 0)
            (b / "原名.md").write_bytes(b"work")
            self.assertEqual(check([a, b], base), 1)
            git(b, "add", "--", "原名.md")
            self.assertEqual(check([a, b], base), 1)
            (b / "新 文件.md").write_bytes(b"new")
            self.assertIn("新 文件.md", paths(b, base))
            self.assertTrue(docs_only(paths(b, base)))
            self.assertFalse(docs_only(set()))
            self.assertFalse(docs_only({"docs/a.md", "app/build.gradle"}))

    def test_guide_links_and_navigation(self):
        root = Path(__file__).resolve().parents[2]
        guides = sorted((root / "docs/agents").glob("*.md"))
        index = root / "docs/README.md"
        entry = root / "AGENTS.md"
        files = set(git(root, "ls-files", "-z").split("\0"))
        for doc in guides:
            self.assertIn("agents/" + doc.name, index.read_text(encoding="utf-8"))
            self.assertIn("agents/" + doc.name, entry.read_text(encoding="utf-8"))
        for doc in [entry, index, *guides]:
            for href in re.findall(r"\]\(([^)]+)\)", doc.read_text(encoding="utf-8")):
                if href.startswith(("#", "https:", "http:", "mailto:")):
                    continue
                path = (doc.parent / href.split("#")[0]).resolve().relative_to(root).as_posix()
                self.assertTrue(path in files or any(f.startswith(path + "/") for f in files),
                                f"{doc.name} 失效引用 {href}")
