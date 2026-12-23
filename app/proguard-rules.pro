# 时间驿站 Release 混淆规则（M8）
# Room 生成的实现类通过反射按名字加载，保留其构造与 DAO 实现。
-keep class com.personal.timestation.data.local.**_Impl { *; }
-keep class * extends androidx.room.RoomDatabase { <init>(); }
-keep @androidx.room.Entity class * { *; }
-keepclassmembers class * { @androidx.room.* <methods>; }

# 备份按列名读写，实体字段名参与数据库列名，不能混淆（Room 已用 @ColumnInfo 或字段名）。
-keepclassmembers class com.personal.timestation.data.local.** { <fields>; }

# 枚举 valueOf 用于字符串恢复
-keepclassmembers enum * { *; }

# 通知/闹钟用到的组件由清单声明，保留入口。
-keep class com.personal.timestation.notify.** { *; }
-keep class com.personal.timestation.timer.TimerService { *; }
-keep class com.personal.timestation.timer.TimerAlarmReceiver { *; }

# 保留行号，崩溃栈可读
-keepattributes SourceFile,LineNumberTable
-renamesourcefileattribute SourceFile
