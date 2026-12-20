# The app keeps no reflection of its own; its libraries ship their own rules, but for one.
#
# Room makes a database by finding its generated implementation by name and calling its constructor, which nothing
# calls directly: R8's full mode otherwise takes the class for one never made, and WorkManager (which Glance's widgets
# run on) cannot open its database.
-keep class * extends androidx.room.RoomDatabase { <init>(); }
