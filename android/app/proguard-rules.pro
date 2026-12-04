# R8 rules for Polso's release build. Libraries bring their own rules (the Claude SDK, Glance);
# these cover what only Polso's own code does.

# The Claude SDK pulls in optional integrations (Jackson modules, Kotlin reflection) that refer to classes Android does not have.
-dontwarn java.beans.**
-dontwarn javax.annotation.**
-dontwarn org.slf4j.**
# An annotation used only while the SDK's own libraries were built; it is not needed on the phone.
-dontwarn com.google.auto.value.**
