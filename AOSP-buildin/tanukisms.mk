# Inherit this makefile in device.mk or vendor common.mk:
# $(call inherit-product-if-exists, packages/apps/TanukiSMS/tanukisms.mk)

PRODUCT_PACKAGES += \
    TanukiSMS \
    privapp-permissions-tanukisms.xml
