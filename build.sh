#!/data/user/0/app.dsh.mobile/files/engine/extensions/bash/bin/bash
# 记一笔 — 不用 Gradle 的构建脚本
# 依赖：aapt2 / javac(JDK21) / d8 / zipalign / apksigner / zip / $HOME/android.jar
set -euo pipefail

ROOT="$(cd "$(dirname "$0")" && pwd)"
APP="$ROOT/app/src/main"
OUT="$ROOT/build"
KEYSTORE="$ROOT/ledger.keystore"
# 签名口令不进仓库：优先读环境变量 KS_PASS，其次读 $HOME/.ledger-ks-pass（建议 chmod 600），
# 两处都没有就明确报错退出，绝不回落到任何写死的口令。
KS_PASS_SRC="环境变量 KS_PASS"
if [ -z "${KS_PASS:-}" ] && [ -f "$HOME/.ledger-ks-pass" ]; then
  KS_PASS="$(cat "$HOME/.ledger-ks-pass")"
  KS_PASS_SRC="$HOME/.ledger-ks-pass"
fi
if [ -z "${KS_PASS:-}" ]; then
  echo "错误：没有签名口令。export KS_PASS=<口令>，或把口令写进 \$HOME/.ledger-ks-pass" >&2
  exit 1
fi
ALIAS="ledger"
ANDROID_JAR="${ANDROID_JAR:-$HOME/android.jar}"
# 本机 android.jar 是纯 class 桩，没有 resources.arsc：资源链接必须用设备上的 framework-res.apk
FRAMEWORK_RES="${FRAMEWORK_RES:-/system/framework/framework-res.apk}"

# 只做环境自检、不编译不涨版本号：bash build.sh --check-env
if [ "${1:-}" = "--check-env" ]; then
  echo "签名口令：已从 ${KS_PASS_SRC} 解析（${#KS_PASS} 字符）"
  if [ -f "$KEYSTORE" ]; then echo "keystore：$KEYSTORE（存在）"; else echo "keystore：$KEYSTORE（不存在，首次构建会自动生成）"; fi
  if [ -r "$FRAMEWORK_RES" ]; then echo "framework-res：$FRAMEWORK_RES（可读）"; else echo "framework-res：$FRAMEWORK_RES（不可读）"; fi
  if [ -r "$ANDROID_JAR" ]; then echo "android.jar：$ANDROID_JAR（可读）"; else echo "android.jar：$ANDROID_JAR（不可读）"; fi
  echo "版本号：$(cat "$ROOT/version.txt" 2>/dev/null || echo 未知)"
  exit 0
fi

# ---------- 版本号 ----------
# 版本号不再手改：每次构建自动 +1，写回 root 的 version.txt。
# versionCode 单调递增（覆盖安装必须），versionName 用 主.次.build 便于肉眼认代。
VFILE="$ROOT/version.txt"
# version.txt 只存 build 计数："1.0.7" → build=7。
# 主.次 版本由 MAJOR / MINOR 环境变量控制，默认 1.0；要发 1.1 就 `MAJOR=1 MINOR=1 bash build.sh`。
MAJOR="${MAJOR:-1}"
MINOR="${MINOR:-0}"
PREV_BUILD=0
if [ -f "$VFILE" ]; then
  PREV_BUILD=$(cut -d. -f3 "$VFILE" 2>/dev/null || echo 0)
  case "$PREV_BUILD" in ''|*[!0-9]*) PREV_BUILD=0 ;; esac
fi
if [ -n "${NO_BUMP:-}" ]; then
  BUILD=$PREV_BUILD
else
  BUILD=$((PREV_BUILD + 1))
fi
VERSION_CODE=$BUILD
VERSION_NAME="$MAJOR.$MINOR.$BUILD"

[ -f "$ANDROID_JAR" ] || { echo "缺少 android.jar: $ANDROID_JAR"; exit 1; }
[ -f "$FRAMEWORK_RES" ] || { echo "缺少 framework-res.apk: $FRAMEWORK_RES"; exit 1; }

echo "==> 版本 $VERSION_NAME (versionCode $VERSION_CODE)"

echo "==> 清理"
rm -rf "$OUT"
mkdir -p "$OUT/classes" "$OUT/dex" "$OUT/gen"

echo "==> 编译资源 (aapt2 compile)"
aapt2 compile --dir "$APP/res" -o "$OUT/res.zip"

echo "==> 链接资源 (aapt2 link)"
aapt2 link \
  -o "$OUT/base.apk" \
  -I "$FRAMEWORK_RES" \
  --manifest "$APP/AndroidManifest.xml" \
  "$OUT/res.zip" \
  --java "$OUT/gen" \
  --min-sdk-version 21 \
  --target-sdk-version 36 \
  --version-code $VERSION_CODE --version-name "$VERSION_NAME" \
  --auto-add-overlay

echo "==> 编译 Java (javac)"
find "$APP/java" "$OUT/gen" -name '*.java' > "$OUT/sources.txt"
# javac 必须自己决定成败：不能只看"classes 目录里有没有 class"，
# 否则只要有一个类编过，残缺的 class 就会被打进 dex，脚本照样打印 OK。
if ! javac -source 8 -target 8 -encoding UTF-8 \
  -bootclasspath "$ANDROID_JAR" \
  -d "$OUT/classes" \
  @"$OUT/sources.txt"; then
  echo "javac 编译失败，终止构建"; exit 1
fi
[ -n "$(find "$OUT/classes" -name '*.class' | head -1)" ] || { echo "javac 没有产出 class，构建失败"; exit 1; }
# 产物必须比源码新，防止把上一轮的 class 打进这一轮的包里
NEWEST_SRC=$(find "$APP/java" "$OUT/gen" -name '*.java' -newer "$OUT/classes" | head -1)
[ -z "$NEWEST_SRC" ] || { echo "警告：$NEWEST_SRC 未被编译进 $OUT/classes"; exit 1; }

echo "==> 转 dex (d8)"
d8 --release --min-api 21 --lib "$ANDROID_JAR" \
  --output "$OUT/dex" $(find "$OUT/classes" -name '*.class')

echo "==> 打包 dex"
cp "$OUT/base.apk" "$OUT/unsigned.apk"
( cd "$OUT/dex" && zip -q "$OUT/unsigned.apk" classes.dex )

echo "==> 对齐 (zipalign)"
zipalign -f 4 "$OUT/unsigned.apk" "$OUT/aligned.apk"

if [ ! -f "$KEYSTORE" ]; then
  echo "==> 生成签名证书"
  keytool -genkeypair -v \
    -keystore "$KEYSTORE" -alias "$ALIAS" \
    -keyalg RSA -keysize 2048 -validity 10000 \
    -storepass "$KS_PASS" -keypass "$KS_PASS" \
    -dname "CN=DSH Ledger, OU=DSH, O=DSH, L=CN, C=CN"
fi

echo "==> 签名 (apksigner)"
apksigner sign \
  --ks "$KEYSTORE" --ks-key-alias "$ALIAS" \
  --ks-pass "pass:$KS_PASS" --key-pass "pass:$KS_PASS" \
  --out "$ROOT/ledger.apk" "$OUT/aligned.apk"

echo "==> 校验签名"
apksigner verify --print-certs "$ROOT/ledger.apk" | head -5

# 每版留一份带版本号的归档：dist/记一笔-<versionName>.apk
mkdir -p "$ROOT/dist"
cp "$ROOT/ledger.apk" "$ROOT/dist/记一笔-$VERSION_NAME.apk"

# 版本号只在 APK 真正落地之后才写回：中途 javac 失败时不能把号吃掉，
# 否则失败一次就得手工把 version.txt 改回去。
[ -n "${NO_BUMP:-}" ] || printf '%s\n' "$VERSION_NAME" > "$VFILE"

echo
echo "OK  $(ls -l "$ROOT/ledger.apk" | awk '{print $5" bytes"}')  $ROOT/ledger.apk"
echo "    版本 $VERSION_NAME (versionCode $VERSION_CODE)"
echo "    归档 $ROOT/dist/记一笔-$VERSION_NAME.apk"
