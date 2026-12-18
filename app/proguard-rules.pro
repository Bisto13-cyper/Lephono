# Lephono has no reflection, no serialisation and no codegen, so R8 needs no keep rules
# of its own. Compose and AndroidX ship their consumer rules.
-dontwarn org.jetbrains.annotations.**
