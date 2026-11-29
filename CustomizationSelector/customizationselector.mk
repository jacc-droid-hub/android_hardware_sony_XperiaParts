# CustomizationSelector: picks the Sony *_tar.mbn modem config for the inserted SIM (yoshino, nile).
#
# SIM -> SIM config id: res/xml/service_providers.xml (MCC/MNC/GID1/...)
# SIM config id -> customization id: res/xml/configuration_selectors.xml
# customization id -> modem variant: modem-config/<id>/modem.conf
# The variant is matched against the device's /system/etc/customization/modem/*<variant>_tar.mbn.
# Ids whose variant the device has no config for fall back to the generic IR.51/IR.92 config.
#
# A device can replace a modem.conf by copying its own to the same path in its product makefile
# before inheriting this one (the first PRODUCT_COPY_FILES entry for a path wins), or overlay the
# xml files under hardware/sony/XperiaParts/CustomizationSelector/res.

PRODUCT_PACKAGES += \
    CustomizationSelector

PRODUCT_COPY_FILES += \
    $(foreach f,$(shell find hardware/sony/XperiaParts/CustomizationSelector/modem-config -type f -name modem.conf -printf '%P\n'),\
        hardware/sony/XperiaParts/CustomizationSelector/modem-config/$(f):$(TARGET_COPY_OUT_SYSTEM)/etc/customization/modem/$(f))
