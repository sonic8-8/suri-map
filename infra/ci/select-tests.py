#!/usr/bin/env python3
"""직전 성공 빌드 뒤에 바뀐 코드에 영향받는 Backend, Frontend 테스트를 고른다. code-map.Dockerfile 이미지에서 실행한다.

<out>/selection.json에 affected-tests.py --json 결과를 쓴다. <out>/backend.txt와 <out>/frontend.txt에는 전체 실행이면 full을,
아니면 고른 테스트를 한 줄에 하나씩 쓴다. 고른 테스트가 없으면 빈 파일이다.

usage: select-tests.py <base> <out>
"""
import json
import subprocess
import sys
import tempfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / 'brain/code-map'))
import build

base, out = sys.argv[1], Path(sys.argv[2])
# 이미지에는 Android SDK가 없다. Android 클래스를 뺀 지도로도 Backend와 Frontend 테스트는 똑같이 골라진다.
build.compile_jvm = lambda repo: None
with tempfile.TemporaryDirectory() as tmp:
    db = tmp + '/map-index.db'
    build.build(str(ROOT), db, build.default_ts(str(ROOT)))
    selected = subprocess.run([sys.executable, '-I', str(ROOT / 'agents/scripts/affected-tests.py'), '--db', db, '--json', base, 'HEAD'],
                              stdout=subprocess.PIPE, text=True, check=True).stdout
print(selected)
(out / 'selection.json').write_text(selected, encoding='utf-8')
for platform in ('backend', 'frontend'):
    tests = json.loads(selected)['platforms'][platform]['tests']
    (out / f'{platform}.txt').write_text(tests if tests == 'full' else '\n'.join(tests or []), encoding='utf-8')
