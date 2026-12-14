# 静态检查：res/layout* 里凡写了 TextAppearance.ReBili.* 的元素，必须同时写 android:textSize（反馈 #469）。
# 用法：在仓库根目录 `python tools/appearance/check_text_styles.py`；有违规时退出码 1。
#
# 为什么：TextViewStyle 的 android:textSize 会压过 android:textAppearance 里的字号（styles.xml 的 14sp），
# 于是「换界面风格时字号不跟着变」。凡是声明了 ReBili 文本角色的元素都得自己写字号；
# 例外是 PageTitle —— 它的设计值就是 14sp，各页面顶栏本来也不该随风格变。
import os
import re
import sys

RES = os.path.join(os.path.dirname(os.path.abspath(__file__)), '..', '..', 'app', 'src', 'main', 'res')
# 白名单：这些文本角色不要求自带 textSize（原因见文件头）
WHITELIST = {'TextAppearance.ReBili.PageTitle', 'TextAppearance.ReBili.SegmentedTab'}

ELEMENT = re.compile(r'<([A-Za-z][\w.]*)((?:[^<>]|"[^"]*")*?)(/?)>', re.S)


def check_file(path):
    with open(path, encoding='utf-8') as fp:
        text = fp.read()
    bad = []
    for m in ELEMENT.finditer(text):
        block = m.group(2)
        roles = re.findall(r'@style/(TextAppearance\.ReBili\.[\w.]+)', block)
        roles = [r for r in roles if r not in WHITELIST]
        if not roles:
            continue
        if re.search(r'(^|\s)android:textSize\s*=', block):
            continue
        line = text.count('\n', 0, m.start()) + 1
        bad.append('%s:%d  <%s> 缺 android:textSize（%s）' % (os.path.basename(path), line, m.group(1), ', '.join(roles)))
    return bad


def main():
    problems = []
    for name in sorted(os.listdir(RES)):
        if name != 'layout' and not name.startswith('layout-'):
            continue
        d = os.path.join(RES, name)
        if not os.path.isdir(d):
            continue
        for fn in sorted(os.listdir(d)):
            if fn.endswith('.xml'):
                problems.extend(check_file(os.path.join(d, fn)))
    if problems:
        print('发现 %d 处 ReBili 文本角色没写 android:textSize：' % len(problems))
        for p in problems:
            print('  ' + p)
        return 1
    print('OK：所有 ReBili 文本角色都自带 android:textSize（PageTitle / SegmentedTab 除外）')
    return 0


if __name__ == '__main__':
    sys.exit(main())