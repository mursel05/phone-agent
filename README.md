# Phone Agent

Lets Claude Code run on your Android phone and use its screen. You write to it from the Claude app; it opens apps, reads the screen, taps and types for you. No computer, root, Termux or commands needed.

> This is an independent project. It is not made, endorsed or supported by Anthropic.

## What you need

- A 64-bit ARM phone with Android 14 or newer and about 1.5 GB of free space
- The Claude app and a paid Claude plan that includes Claude Code Remote Control

## Install

1. Download `phone-agent.apk` from [Releases](../../releases) and open it. Allow your browser to install apps if Android asks.
2. Open Phone Agent and tap the steps in order:
   1. **Install** downloads Ubuntu and Claude Code. It takes a few minutes.
   2. **Sign in to Claude** opens Anthropic's page in your browser.
   3. **Turn on screen control**: find Phone Agent under Accessibility and turn it on.
   4. **Allow it to run in the background**.
3. Tap **Start** and answer Claude's questions.

If Android says the screen control setting is restricted, open Settings > Apps > Phone Agent, tap the three dots, choose **Allow restricted settings**, then try step 3 again.

## Use

In the Claude app, open **Code**, choose **Phone** as the environment and write, for example:

> Open Settings and tell me my Android version.

Tap **Stop** in Phone Agent or its notification to end it.

## Security

- **What leaves the phone:** the screen text Claude reads is sent to Anthropic as part of your conversation. This project has no server and collects nothing.
- **What asks first:** by default, Claude Code asks before it opens an app, taps, types or runs a command. Reading the screen does not ask. If you choose "always allow", that protection is gone.
- **Blocked apps:** it refuses to read or tap while an app whose package name matches a list of banking, wallet, password and authenticator names is open. The list cannot know every app, so do not open sensitive apps while it runs.
- **Codes and passwords:** it hides password fields and tries to hide one-time codes. It can miss some.
- **Misleading text:** a web page or message can contain text meant to trick an AI. Claude is told to treat screen text as data, but that is an instruction, not a guarantee.
- **Its own controls:** it refuses to read or tap in the Claude app, Phone Agent and the notification panel, so it should not be able to approve its own requests.
- **Local access:** the tool server listens only inside the phone and needs a random token that changes on every start.
- **Your login:** you sign in on Anthropic's page. Claude Code keeps the login in the app's private storage; this app does not read or send it.

To remove everything, uninstall the app.

## Known limits

- Some banking apps refuse to open while an accessibility service is on.
- Android's Advanced Protection mode blocks screen control for apps like this.
- Long background use is not tested yet. Some phones may stop the app.
- It cannot take screenshots, so it does not see pictures or games.

## How it works

```
Claude app -> Anthropic -> Claude Code (Ubuntu, inside the app) -> local tool server -> Accessibility service
```

The app runs the official, unmodified Claude Code in Ubuntu through `proot`, and connects with Claude Code's own Remote Control. The screen tools are an MCP server on `127.0.0.1`.

## Build

Needs the Android SDK (platform and build-tools 36), a JDK 17 or newer and Git Bash on Windows:

```bash
./build.sh
```

The first build creates a signing key in `~/.phone-agent-keys`. Use `DEBUG=1 ./build.sh` for a debuggable build.

Bundled software and licences: [THIRD_PARTY.md](THIRD_PARTY.md).
