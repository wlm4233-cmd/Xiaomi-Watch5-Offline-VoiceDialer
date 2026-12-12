# Download required third-party open-source binaries for building:
# 1. sherpa-onnx Android AAR (v1.13.8, includes armeabi-v7a)
# 2. Alibaba DAMO Paraformer-zh-small int8 Mandarin model (2024-03-09)

$ErrorActionPreference = "Stop"
$root = Split-Path -Parent $MyInvocation.MyCommand.Path
$downloads = Join-Path $root "downloads"
$libsDir = Join-Path $root "app\libs"
$modelDir = Join-Path $root "app\src\main\assets\model"

New-Item -ItemType Directory -Force -Path $downloads, $libsDir, $modelDir | Out-Null

Write-Host "[1/2] Downloading sherpa-onnx-1.13.8.aar..."
curl.exe -fL --retry 2 "https://github.com/k2-fsa/sherpa-onnx/releases/download/v1.13.8/sherpa-onnx-1.13.8.aar" -o (Join-Path $libsDir "sherpa-onnx.aar")

Write-Host "[2/2] Downloading Paraformer-zh-small int8 Mandarin model..."
$tarPath = Join-Path $downloads "paraformer-zh-small.tar.bz2"
curl.exe -fL --retry 2 "https://github.com/k2-fsa/sherpa-onnx/releases/download/asr-models/sherpa-onnx-paraformer-zh-small-2024-03-09.tar.bz2" -o $tarPath

Write-Host "Extracting model.int8.onnx and tokens.txt..."
python -c "
import tarfile, os, shutil
with tarfile.open(r'$tarPath', 'r:bz2') as tf:
    for m in tf.getmembers():
        bn = os.path.basename(m.name)
        if bn in ('model.int8.onnx', 'tokens.txt'):
            with tf.extractfile(m) as src, open(os.path.join(r'$modelDir', bn), 'wb') as dst:
                shutil.copyfileobj(src, dst)
            print('Extracted:', bn)
"
Write-Host "Done! You can now build with Gradle (:app:assembleDebug)."
