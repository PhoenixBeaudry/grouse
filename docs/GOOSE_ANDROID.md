# Grouse Phoenix for Android

This branch adds Android controls for the Phoenix Goose server extensions. Install the APK as **Grouse Phoenix** (`id.gauvin.grouse.phoenix`). The original Grouse app can stay installed. The apps have separate settings, keys, local drafts and caches. Connecting to the same server shows the same server-side chats. Deleting a chat removes it on the server for all clients.

## Connect to your server

1. Join the server's network or tailnet. Enter its hostname without a scheme, port, Goose secret key and an absolute working directory on the server.
2. Leave **Verify server certificate** on. For a publicly trusted certificate, leave the CA field blank. For a private CA, paste its PEM certificate.
3. For a self-signed server, paste a trusted Goose Desktop pin into that field. The pin is `sha256/` followed by the base64-encoded SHA-256 digest of the entire DER leaf certificate. It must come from an independently trusted source. A changed certificate will fail verification until you check and replace the pin.
4. Tap **Connect**. For ordinary Goose sessions, the optional operator assistant and push setup are unnecessary.

To produce a pin from a public server certificate obtained through a trusted channel, run

```sh
printf 'sha256/'
openssl x509 -in server.pem -outform DER | openssl dgst -sha256 -binary | openssl base64 -A
printf '\n'
```

## Work from a phone

- Open **Agents** in a chat to inspect the team. Select a worker to read its recent output, review its task, follow dependencies, or check files, model and token use. A completed worker can have a partial or blocked outcome. The server decides whether guidance and stop actions are available. Stopping a worker does not stop the entire chat.
- Use the timer beside the composer to prepare a goal, then send it. You can also enter `/goal 10h Compare storage technologies and document the evidence`. Choose a whole number of minutes, hours or days from one minute through seven days. Open the goal to inspect checkpoints, pause, resume, request a final synthesis, or clear the goal.
- An acknowledged interactive turn on a compatible WebSocket server can continue after the phone disconnects. Reopen the chat to reattach. Use Stop to cancel. If connectivity fails before the server acknowledges a send, check the chat before retrying. The app does not automatically repeat an uncertain send.
- Answer time-sensitive questions from the coordinator or a worker in the originating chat. Suggested answers are optional. Offline delivery depends on reconnecting before the server's deadline.
- After a server restart or reported memory failure, check the interruption details and review outstanding work before sending more. The app does not set compute limits or override the server's compaction policy.

Older Goose servers retain standard chat and the existing activity view. Timer and team controls require the fork's session endpoints. Roam has its own connection lifecycle. The Android app cannot keep an offline server running.

## Rebuild

Use the repository's pinned toolchain and run `just android-libs` whenever the Rust core changes. Commit both generated Kotlin copies and the ARM64 and x86-64 libraries. Run `just android` for a development build. For signed sideloads, supply the existing `GROUSE_*` signing variables to Gradle and run `assembleRelease` in `clients/android`. Use the same private key and a higher version code for future updates. Keep signing keys, connection profiles and APKs outside the repository.
