# R8 rules for Polso's release build. Libraries bring their own rules (the Claude SDK, Health Connect, ML Kit, Glance);
# these cover what only Polso's own code does.

# "Export my data" turns Health Connect records into JSON by calling their getters reflectively (HealthExport.bean),
# so the getters must keep their names.
-keepclassmembers class androidx.health.connect.client.records.** {
    public *** get*();
    public boolean is*();
}

# The Claude SDK pulls in optional integrations (Jackson modules, Kotlin reflection) that refer to classes Android does not have.
-dontwarn java.beans.**
-dontwarn javax.annotation.**
-dontwarn org.slf4j.**
