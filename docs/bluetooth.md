# Bluetooth phone in the launcher

The phone runs on the head unit's own Bluetooth module (module 2, `blink` on
`/dev/BT_serial`, HFP + A2DP + PBAP). The launcher replaces the vendor app
`com.syu.bt`: the Phone shortcut (or one pointing at `com.syu.bt`) opens the
Phone screen.

| Piece | File | What |
|---|---|---|
| Client | `syu/client/BtClient.kt` | state from `update()`, commands through `SyuBridge.cmd` |
| Call overlay | `ui/phone/CallOverlay.kt` | above every screen while `U_PHONE_STATE` is 3, 4, 5 or 7 |
| Phone screen | `ui/phone/PhoneScreen.kt` | keypad, contacts, call log, devices, microphone |
| Widget | `ui/widget/PhoneWidget.kt` | home tile `PHONE` (add it from the widget library) |
| Music | `MainActivity.kt` | Now Playing shows BT ID3 (0/1/26) and drives `C_BTAV_*` when BT is the source |

## Commands used (FinalBt)

| Action | Command | Arguments sent |
|---|---|---|
| Dial | `C_DIAL` 7 | strs[0] = number |
| Redial | `C_REDIAL` 8 | — |
| Answer | `C_PICKUP` 9 | — |
| Hang up | `C_HANG` 10 | — |
| Decline | `C_REJECT_RING` 11 | — |
| DTMF | `C_KEY` 6 | ints[0] = 0–9, 10 `*`, 11 `#` (to confirm) |
| Mute | `C_BT_MIC_MUTE` 50 | ints[0] = 1 / 0 |
| Call audio car ↔ phone | `C_HFP` 14 | — (toggle) |
| Auto-answer | `C_AUTOPICK` 28 | ints[0] = 1 / 0 — a setting, not "answer now" |
| Paired list / search | `C_QUERY_PAIR` 5 / `C_DISCOVER` 20 | — |
| Connect | `C_CONNECT_DEVICE` 24 | ints[0] = list index, strs[0] = address (format to confirm) |
| Disconnect | `C_LINK_CUT` 13 | — |
| Contacts / call log | `C_DOWNLOAD_BOOK` 26 / `C_BT_*_RECORD` 35–37 | — |
| Music | `C_BTAV_PREV/NEXT/PLAYPAUSE` 0/1/2 | — |
| Mic gain | `C_MIC_VOL` 22 | ints[0] (range to confirm) |
| Mic type | MAIN `C_MIC_TYPE` 71 | ints[0], after a confirmation dialog |

## Not established yet

No decompiled `com.syu.bt` is available, so the payloads of `U_PAIR_LIST` 5,
`U_SEARCH_LIST` 24, `U_BOOK` 22 and `U_RECORD` 35 are parsed loosely (a MAC or a
phone number is recognised wherever it sits). The Phone screen's
« Détails techniques » shows the raw payloads and the last commands with their
result: a photo of it is enough to fix a parser.

The values of `C_MIC_TYPE` are in no source we have. The car's factory phone
(the CarUi decoder 0450 keeps the original system alive) is read only, through
CANBUS ids 109/110/111/159/160 and `U_CAR_BT_ON` 1015.
