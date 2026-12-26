# SyuBridge — the one link to the head unit

Package `com.openlauncher.app.syu`. Everything that reads the head unit goes
through it: the vehicle data on the home screen, sound, Bluetooth and radio
states, and every diagnostic tool.

## Rules it enforces

| Rule | How |
|---|---|
| One bind to `com.syu.ms` | `SyuBridge.get(context)` is process-wide and reference-counted (`acquire()` / `release()`) |
| Bind by action `com.syu.ms.toolkit` + package `com.syu.ms` | First action tried; the one validated on the unit |
| Fallback | Action `com.syu.ms` (vendor `FinalMain.BROADCAST_MS_ACTION`) when the first is refused, dies or does not answer in 6 s; then alternate with pauses of 2, 5, 10, 30 s |
| Automatic reconnection | Binder death, lost or dead binding → new bind; every open `Subscription` is registered again |
| `register(cb, id, 1)` always | `SyuBridge.REGISTER_FLAG`, the only flag ever passed |
| No `get()` on module 7 | `SyuBridge.get()` returns `NotAsked` for CANBUS without calling it |
| `cmd()` only where allowed | `SyuBridge.cmd()` is the one path to `IRemoteModule.cmd`; `SyuCommandPolicy` lets through module 2 (BT, user taps) and MAIN `C_MIC_TYPE` 71 (after a confirmation). **Nothing on module 7**: `C_CANBUS_FRAME_TO_MCU` (1008/1012/1013) writes on the vehicle bus — `ForbiddenCanbusCommands` lists them. The last 40 commands and their result are kept (`bridge.commands`) |

## Layout

```
syu/
  SyuBridge.kt          bind, reconnect, subscriptions, get(), cmd() behind the policy
  SyuCommandPolicy.kt   which cmd() may be sent: module 2, MAIN C_MIC_TYPE, never module 7
  SyuGet.kt             get() decoded by hand: refused / accepted without value / value (+ raw bytes)
  SyuValue.kt           (ints, floats, strings) payload + SyuListener
  FinalMainCanbus.kt    SyuModule codes, FinalMain U_ codes, FinalCanbus U_ codes (from the reverse)
  FinalBtSoundRadio.kt  FinalBt, FinalSound, FinalRadio
  EvoqueCan.kt          per-car ids of decoder 0450 ZHTD (ex VendorIds.kt)
  SyuLabels.kt          names for (module, id), for diagnostics
  client/
    SyuModuleClient.kt  base: subscribe ids, keep raw payloads, fold into a typed StateFlow
    MainClient.kt       module 0: reverse, illumination, ACC, battery, camera, mic, radar
    RadioClient.kt      module 1
    BtClient.kt         module 2: phone state, calls, A2DP/ID3, pairing, PBAP — see docs/bluetooth.md
    SoundClient.kt      module 4: volume (U_VOL 2), mute, source
    CanbusClient.kt     module 7: engine, speed, gear, outside temp, fuel, lights (ex CanVehicleReader)
viewmodel/
  VehicleViewModel.kt   owns the bridge + clients + OBD; exposes vehicle, main, sound, bt, canbus, radio
diagnostic/
  UnitVerification.kt   « Vérification unité » → verif-v2.txt
  SyuProbe.kt …         the former probes and dumps, now on the bridge
ui/screen/DiagnosticScreen.kt  the single Diagnostic screen
```

## Per-car ids versus FinalCanbus

Below 256, the CANBUS ids are redefined by the decoder class. On this car id 101
is the right indicator for `Callback_0450_ZHTD`, while the generic FinalCanbus
calls 101 `U_CAR_BACKCAR`. The unit verification records 101 through the reverse
and indicator steps so the question is settled on the car, not guessed.
