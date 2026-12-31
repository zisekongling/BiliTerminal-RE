"""只读比对同仓库工作树的写入范围。不会拉取代码或启动 Gradle。"""
import argparse
from pathlib import Path
import subprocess
import sys

from regression import recommend


def git(root, *args):
    return subprocess.check_output(["git", "--no-optional-locks", "-C", str(root), *args]).decode("utf-8")


def paths(root, base):
    """分别读取各层，保留先提交再回改、重命名两端和新文件。"""
    result = set()
    for args in [
        ("diff", "--name-only", "--no-renames", "-z", base, "HEAD", "--"),
        ("diff", "--name-only", "--no-renames", "-z", "--cached", "HEAD", "--"),
        ("diff", "--name-only", "--no-renames", "-z", "--"),
        ("ls-files", "--others", "--exclude-standard", "-z", "--"),
    ]:
        result.update(filter(None, git(root, *args).split("\0")))
    return result


def docs_only(files):
    return bool(files) and all(p.endswith(".md") or p.startswith("docs/") for p in files)


def check(roots, base):
    common = {Path(git(r, "rev-parse", "--path-format=absolute", "--git-common-dir").strip()).resolve()
              for r in roots}
    if len(common) != 1:
        raise ValueError("仅可比较同一仓库的 worktree")
    revisions = [git(r, "rev-parse", "HEAD").strip() for r in roots]
    target = git(roots[0], "rev-parse", "--verify", "--end-of-options", base + "^{commit}").strip()
    ancestor = git(roots[0], "merge-base", "--octopus", target, *revisions).strip()
    print("共同基线", ancestor)
    owners = {}
    for i, root in enumerate(roots):
        files = paths(root, ancestor)
        print(f"工作树 {i+1}  HEAD {revisions[i]}  {len(files)} 个路径")
        for p in sorted(files):
            owners.setdefault(p.casefold(), []).append((i+1, p))
    if revisions != [git(r, "rev-parse", "HEAD").strip() for r in roots]:
        raise ValueError("检查中 HEAD 变化，请暂停写入后重试")
    files = {p for group in owners.values() for _, p in group}
    if docs_only(files):
        print("仅文档：检查差异、脚本自测和 Markdown。")
    else:
        print("完整验证：按构建分册串行执行 Gradle。")
        print("补充回归：", "、".join(recommend("\n".join(sorted(files)))) or "按模块核对")
    conflicts = [group for group in owners.values() if len({i for i, _ in group}) > 1]
    for group in conflicts:
        print("重叠", " / ".join(f"{i} {p!r}" for i, p in group))
    if conflicts:
        return 1
    print("未发现文件重叠，仍须复核接口与集成结果。")
    return 0


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--base", default="origin/main", help="开工时记录的共同基线")
    parser.add_argument("peers", nargs="*", type=Path, help="其余工作树根目录")
    options = parser.parse_args()
    try:
        roots = [Path(git(p, "rev-parse", "--show-toplevel").strip()).resolve()
                 for p in [Path.cwd(), *options.peers]]
        if len(set(roots)) != len(roots):
            raise ValueError("同一工作树不能重复比较")
        sys.exit(check(roots, options.base))
    except (OSError, ValueError, subprocess.CalledProcessError) as err:
        print("无法判断，请完整验证并检查基线和路径。", err, file=sys.stderr)
        sys.exit(2)
