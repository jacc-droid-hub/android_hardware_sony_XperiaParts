# XperiaParts: device settings shared by the Sony devices.
#
# In the device's BoardConfig:
#   BOARD_VENDOR_SEPOLICY_DIRS += hardware/sony/XperiaParts/sepolicy/vendor
# In the device's product makefile:
#   $(call inherit-product, hardware/sony/XperiaParts/xperiaparts.mk)
# and declare what the device has (anything not declared is hidden):
#   ro.vendor.xperiaparts.glove.node=<sysfs node>     [.on=<value> .off=<value>, default 1/0]
#   ro.vendor.xperiaparts.stamina.node=<sysfs node>   [.on=<value> .off=<value>, default 1/0]
#   ro.vendor.xperiaparts.ultradim.node=<backlight full-scale current node>
#   ro.vendor.xperiaparts.fps.node=<panel refresh rate node>  .values=<Hz>[=<value>],...  .default=<Hz>
#   vendor.ultra_dim.default=<normal value>  vendor.ultra_dim.low=<dimmed value>
# XperiaParts sets persist.sys.touch.glove_mode and sys.xperiaparts.{stamina,ultradim}, and
# init.xperiaparts.rc writes them to the nodes.
# Devices whose modem uses Sony's *_tar.mbn configs (yoshino, nile) also inherit
# hardware/sony/XperiaParts/CustomizationSelector/customizationselector.mk for the modem switcher.

PRODUCT_PACKAGES += \
    XperiaParts \
    init.xperiaparts.rc
