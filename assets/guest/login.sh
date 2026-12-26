#!/bin/bash
cd /root/phone-agent || exit 1
claude auth login
claude auth status >/dev/null 2>&1 && touch /root/.phone-agent/signed-in
