#!/usr/bin/env bash
# Downloads the exact binaries the bridge was tested with into $BRIDGE_DIR/bin and checks SHA-256.
# Needs: curl, tar, sha256sum. No Java needed (signal-cli native build).
set -euo pipefail
umask 077
BRIDGE_DIR="${BRIDGE_DIR:-$HOME/shapat-bridge-runtime}"
SIMPLEX_VER=v7.1.4
SIGNAL_VER=0.14.10
SIMPLEX_SHA=15a64d3fe75782900b3686aed0f635569b1f3526c47139ff30ac1ce1a50189ca
SIGNAL_SHA=db9297789c5bbc6131df505d2f37abe43efa0b54200585f5e56b478e1cd93916

mkdir -p "$BRIDGE_DIR/bin" "$BRIDGE_DIR/dl"
chmod 700 "$BRIDGE_DIR"
cd "$BRIDGE_DIR/dl"
curl -fsSL -o simplex-chat "https://github.com/simplex-chat/simplex-chat/releases/download/$SIMPLEX_VER/simplex-chat-ubuntu-24_04-x86_64"
curl -fsSL -o signal-cli.tar.gz "https://github.com/AsamK/signal-cli/releases/download/v$SIGNAL_VER/signal-cli-$SIGNAL_VER-Linux-native.tar.gz"
echo "$SIMPLEX_SHA  simplex-chat" | sha256sum -c -
echo "$SIGNAL_SHA  signal-cli.tar.gz" | sha256sum -c -
mkdir -p sc && tar -xzf signal-cli.tar.gz -C sc
install -m 700 simplex-chat "$BRIDGE_DIR/bin/simplex-chat"
install -m 700 "$(find sc -type f -name signal-cli | head -1)" "$BRIDGE_DIR/bin/signal-cli"
"$BRIDGE_DIR/bin/simplex-chat" --version
"$BRIDGE_DIR/bin/signal-cli" --version
