# The blocked hosts filter is stored with Java serialization, which names its classes and fields.
-keep class acr.browser.lightning.adblock.util.** implements java.io.Serializable { *; }
