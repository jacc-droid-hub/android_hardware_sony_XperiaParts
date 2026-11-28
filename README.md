# XperiaParts

Device settings for Sony Xperia devices on LineageOS 17.1 / RR-Q, shared by the yoshino, nile,
tama and edo trees. Synced to `hardware/sony/XperiaParts`.

* `XperiaParts/`: the settings app: glove mode, touch stamina, the Ultra Dim quick settings tile,
  and the front end for CustomizationSelector.
* `CustomizationSelector/`: OpenCustomizationSelector, the open modem switcher for devices whose
  modem loads Sony's `*_tar.mbn` configs. When no config matches the SIM it falls back to the
  generic IR.51/IR.92 (VoLTE) profile.
* `init/init.xperiaparts.rc` and `sepolicy/vendor/`: apply the settings to the device's sysfs nodes.

See `xperiaparts.mk` for how a device enables it and declares its nodes.

Both apps came from `android_device_sony_yoshino-common` (`hardware/XperiaParts`,
`hardware/OpenCustomizationSelector`) by Shashank Verma (shank03) and Alexander Grund
(Flamefire); their history is kept.
