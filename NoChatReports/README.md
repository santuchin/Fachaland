# NoChatReports

Standalone packet-level plugin for **Paper 26.3** (Java 25) that removes Mojang chat reporting signatures and the `"Chat messages can't be verified"` client warning toast.

## What it does

- Rewrites `ClientboundLoginPacket` so `enforcesSecureChat` is `true`, hiding the unverified-chat warning popup on join while keeping `enforce-secure-profile=false` working.
- Converts outgoing `ClientboundPlayerChatPacket` messages into unsigned `ClientboundSystemChatPacket` messages (preserving vanilla chat formatting, `/msg`, `/me`, `/say`, and colors), so chat messages carry no cryptographic signatures and cannot be selected or reported.
- Strips `Action.INITIALIZE_CHAT` and `chatSession` data from `ClientboundPlayerInfoUpdatePacket` so chat signing keys are not distributed to clients.
