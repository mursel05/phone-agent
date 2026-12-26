#!/bin/bash
cd /root/phone-agent || exit 1
exec claude remote-control --name "$HOSTNAME" --spawn same-dir --permission-mode default
