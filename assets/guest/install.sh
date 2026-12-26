#!/bin/bash
set -e
export DEBIAN_FRONTEND=noninteractive
cat > /etc/dpkg/dpkg.cfg.d/no-manuals <<'RULES'
path-exclude=/usr/share/doc/*
path-include=/usr/share/doc/*/copyright
path-exclude=/usr/share/man/*
path-exclude=/usr/share/info/*
RULES
echo "Updating the package list..."
apt-get update -qq
echo "Installing basic tools..."
apt-get install -y -qq --no-install-recommends curl ca-certificates git ripgrep python3 >/tmp/apt.log 2>&1 || { tail -5 /tmp/apt.log; exit 1; }
echo "Installing Claude Code..."
curl -fsSL https://claude.ai/install.sh -o /tmp/claude-install.sh
bash /tmp/claude-install.sh
rm /tmp/claude-install.sh
echo "Removing setup files..."
apt-get clean
rm -rf /var/lib/apt/lists/* /tmp/apt.log
claude --version
