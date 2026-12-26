# Third-party software

The app package contains these unmodified programs, built by the [Termux](https://github.com/termux/termux-packages) project. The app starts `proot` as a separate program.

| File in `lib/arm64-v8a` | Project | Version | Licence |
|---|---|---|---|
| `libproot.so`, `libproot-loader.so` | [proot (Termux fork)](https://github.com/termux/proot) | 5.1.107.105 | GPL-2.0 |
| `libtalloc.so` | [talloc](https://talloc.samba.org/) | 2.6.0 | LGPL-3.0-or-later |
| `libandroid-shmem.so` | [libandroid-shmem](https://github.com/termux/libandroid-shmem) | 0.7 | BSD-3-Clause |

The licence texts are in [`assets/licenses`](assets/licenses). The matching source code and Termux build recipes are attached to every release.

Ubuntu and Claude Code are not included. The app downloads them from Canonical and Anthropic during installation, and their own terms apply.
