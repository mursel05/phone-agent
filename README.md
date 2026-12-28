<img src="docs/logo.svg" width="96" alt="Phone Agent logo">

# Phone Agent

Lets Claude Code run on your Android phone and use its screen. You write to it from the Claude app; it opens apps and settings, reads the screen, taps, holds, swipes, drags and types for you. It can also take a screenshot when the text is not enough, and lock the phone when you ask. No computer, root, Termux or commands needed.

> This is an independent project. It is not made, endorsed or supported by Anthropic.

## What you need

- A 64-bit ARM phone with Android 14 or newer and about 1.5 GB of free space
- The Claude app and a paid Claude plan that includes Claude Code Remote Control

## Install

1. Download `phone-agent.apk` from [Releases](../../releases) and open it. Allow your browser to install apps if Android asks.
2. If Google Play Protect blocks the install, see [Play Protect blocks the install](#play-protect-blocks-the-install).
3. Open Phone Agent and tap the steps in order:
   1. **Install** downloads Ubuntu and Claude Code. It takes a few minutes.
   2. **Sign in to Claude** opens Anthropic's page in your browser.
   3. **Turn on screen control**: find Phone Agent under Accessibility and turn it on. If Android refuses, see [Screen control is blocked](#screen-control-is-blocked).
   4. **Allow it to run in the background**.
4. Tap **Start** and answer Claude's questions.

If Phone Agent shows **Allow notifications**, tap it and turn them on.

If you use [Obtainium](https://github.com/ImranR98/Obtainium), you can [add Phone Agent to it](https://apps.obtainium.imranr.dev/redirect?r=obtainium://app/%7B%22id%22%3A%22dev.mursal.phoneagent%22%2C%22url%22%3A%22https%3A%2F%2Fgithub.com%2Fmursel05%2Fphone-agent%22%2C%22author%22%3A%22mursel05%22%2C%22name%22%3A%22Phone%20Agent%22%2C%22additionalSettings%22%3A%22%7B%5C%22includePrereleases%5C%22%3Atrue%7D%22%7D) to install and update from there.

### Update

When Phone Agent shows **Update available**, tap it, download `phone-agent.apk` and install it over the old one. Do not uninstall first, because that deletes the setup.

### Play Protect blocks the install

Play Protect can block apps that are installed from a file and can control the screen. If the warning has **More details** > **Install anyway**, use that. If it does not:

1. Open the Play Store, tap your profile picture, then **Play Protect**.
2. Tap the gear icon and turn off **Scan apps with Play Protect**.
3. Install the APK.
4. Turn **Scan apps with Play Protect** back on.

Play Protect checks your phone for harmful apps, so do this only if you trust the APK and do not leave it off.

### Screen control is blocked

Android restricts Accessibility for apps installed from a file. Nothing shows during install, and **Allow restricted settings** appears only after you have tried to turn on screen control. You may see **Restricted setting**, **App was denied access** or a greyed out switch.

1. Try to turn Phone Agent on under Accessibility once, then close the message.
2. Open Settings > Apps > Phone Agent (or tap **Open app info** in Phone Agent).
3. Tap the three dots at the top right and choose **Allow restricted settings**, then confirm with your PIN or fingerprint.
4. Turn on screen control again.

## Use

In the Claude app, open **Code**, choose **Phone** as the environment and write, for example:

> Open Settings and tell me my Android version.

Phone Agent notifies you when Claude finishes, stops with an error or waits for your approval. Tap the notification to open the Claude app.

Tap **Stop** in Phone Agent or its notification to end it.

## Security

- **What leaves the phone:** the screen text Claude reads, and any screenshot you approve, is sent to Anthropic as part of your conversation. This project has no server and collects nothing. To look for updates, the app asks GitHub for the list of releases, so GitHub sees your IP address.
- **What asks first:** by default, Claude Code asks before it opens an app, takes a screenshot, taps, swipes, types, presses a key or runs a command. Reading the screen does not ask. If you choose "always allow", that protection is gone.
- **No blocked apps:** it can read and use any app you open or let it open, including banking and password apps. Do not open apps you want to keep private while it runs.
- **Codes and passwords:** it hides password fields and tries to hide one-time codes. In the system panel it hides every number of 4 to 8 digits. It can miss some, such as codes with letters.
- **Screenshots:** they capture one app window, not the system panel or pop-up notifications. None is taken while a password field or a detected code is on the screen, or in apps that block screenshots. Anything written inside a picture cannot be checked or hidden.
- **Misleading text:** a web page or message can contain text meant to trick an AI. Claude is told to treat screen text as data, but that is an instruction, not a guarantee.
- **Its own controls:** it refuses to read or tap in the Claude app, Phone Agent and, by default, the system panel, so it should not be able to approve its own requests.
- **System panel:** you can turn on **Let Claude use notifications and quick settings** in Phone Agent. It is off by default. When it is on, Claude can read and tap notifications from all your apps, including an Allow button for its own request, so asking first no longer protects you. Messages there can contain text meant to trick it, and some codes may not be hidden.
- **Local access:** the tool server listens only inside the phone and needs a random token that changes on every start.
- **Your login:** you sign in on Anthropic's page. Claude Code keeps the login in the app's private storage; this app does not read or send it.

To remove everything, uninstall the app.

## Known limits

- Some banking apps refuse to open while an accessibility service is on.
- Android's Advanced Protection mode blocks screen control for apps like this.
- Long background use is not tested yet. Some phones may stop the app.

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

Phone Agent is released under the [MIT License](LICENSE). Bundled software keeps its own licences: [THIRD_PARTY.md](THIRD_PARTY.md).
