# Dolby Atmos on lmi

The audio configuration is based on raystef66's lmi
[Dolby Atmos integration](https://github.com/raystef66/device_xiaomi_lmi/commit/211360d419d97e8ce40929ef469cfa9583813044)
and its later
[DolbyAtmos app migration](https://github.com/raystef66/device_xiaomi_lmi/commit/5912ebf3aab7ae57ad11f5a14d9747c144318a2d).
This port keeps the Lineage Kona audio HAL and existing audio routes. It adds
software DAP, Dolby volume listeners and AC-3/E-AC-3/JOC/AC-4 codec support.
Android Spatial Audio/head tracking and the reference tree's custom Bluetooth
and USB routes are not part of this port.

In an lmi Android 16 checkout, use the matching local device and sm8250-common
changes and sync these projects:

| Checkout path | Repository | Revision |
| --- | --- | --- |
| `hardware/dolby` | `SM8250-Common/android_hardware_dolby` | `ab184c5383bd4dbef05ac66b650e2d5c7f2c8f2f` |
| `packages/apps/DolbyAtmos` | `crdroidandroid/android_packages_apps_DolbyAtmos` | `5e1a6be693b9d2270b7678b6a2fff403e755bb95` |

Use one `hardware/dolby` project in that checkout. Do not combine this lmi
manifest with another device's manifest pinning a different Dolby backend at
the same path. The build auto-enables Dolby when the standalone app is synced;
use `TARGET_LMI_DOLBY=false` for a baseline build in the same checkout.
