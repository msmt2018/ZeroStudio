#!/usr/bin/env bash
set -e

TOOLS_DIR="/opt/rea-tools"
mkdir -p "$TOOLS_DIR"
cd "$TOOLS_DIR"

HOST="github.com"
API_HOST="api.${HOST}"
PROTO="https://"

echo "=== 1. 下载并校验 jadx-headless-mcp v0.8.0 ==="
JADX_JAR="jadx-headless-mcp-0.8.0-all.jar"
JADX_PATH="1013503897/jadx-headless-mcp/releases/download/v0.8.0/${JADX_JAR}"
EXPECTED_SHA256="4b9a01c23845c123c217840182d2b5f2c26a7ca20dec3d08810b310fc80a2372"

if [ ! -f "$JADX_JAR" ]; then
    curl -L --fail --progress-bar "${PROTO}${HOST}/${JADX_PATH}" -o "$JADX_JAR"
fi

echo "${EXPECTED_SHA256}  ${JADX_JAR}" | sha256sum -c -

echo "=== 2. 获取并解压最新 Ghidra (>=12.2) ==="
GHIDRA_API="${PROTO}${API_HOST}/repos/NationalSecurityAgency/ghidra/releases/latest"
GHIDRA_URL=$(curl -s "$GHIDRA_API" | grep "browser_download_url" | grep "PUBLIC_.*zip" | cut -d '"' -f 4)

if [ -n "$GHIDRA_URL" ]; then
    GHIDRA_ZIP=$(basename "$GHIDRA_URL")
    if [ ! -f "$GHIDRA_ZIP" ]; then
        curl -L --fail --progress-bar "$GHIDRA_URL" -o "$GHIDRA_ZIP"
    fi
    unzip -q -o "$GHIDRA_ZIP" -d "$TOOLS_DIR"
    GHIDRA_DIR=$(find "$TOOLS_DIR" -maxdepth 1 -type d -name "ghidra_*_PUBLIC" | head -n 1)
else
    echo "警告: 未能自动解析 Ghidra 最新地址，请检查网络或代理。"
fi

echo "=== 3. 写入环境变量 (~/.bashrc & ~/.zshrc) ==="
for RC_FILE in "$HOME/.bashrc" "$HOME/.zshrc"; do
    if [ -f "$RC_FILE" ]; then
        sed -i '/REA_JADX_MCP_JAR/d' "$RC_FILE"
        sed -i '/GHIDRA_INSTALL_DIR/d' "$RC_FILE"
        
        echo "export REA_JADX_MCP_JAR=\"${TOOLS_DIR}/${JADX_JAR}\"" >> "$RC_FILE"
        if [ -n "$GHIDRA_DIR" ]; then
            echo "export GHIDRA_INSTALL_DIR=\"${GHIDRA_DIR}\"" >> "$RC_FILE"
        fi
    fi
done

echo "=== 配置完成! 请执行 source ~/.zshrc (或 ~/.bashrc) 后运行 rea doctor ==="
