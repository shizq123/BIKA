# SLF4J 通过 ServiceLoader 按类名反射实例化 provider（见 META-INF/services）
-keep class com.shizq.bika.core.logging.BikaSlf4jServiceProvider { <init>(); }
-dontwarn org.slf4j.**
