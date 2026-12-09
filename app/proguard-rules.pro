# Room 2.6 (via WorkManager 2.10) loads this generated database by reflection during
# AndroidX Startup. Its consumer rule keeps the class, but not the no-arg constructor
# under R8 full mode. Keep that entry point so release builds can start WorkManager.
-keep class androidx.work.impl.WorkDatabase_Impl {
    public <init>();
}
