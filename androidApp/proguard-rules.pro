# Tink names annotations it does not bring along.
-dontwarn com.google.errorprone.annotations.**
-dontwarn javax.annotation.**
# LiveKit's own way of choosing where the sound goes is left out.
-dontwarn com.twilio.audioswitch.**
# Messages to the media server are read by the names of their fields; the small protobuf says so itself, the whole one does not.
-keepclassmembers class * extends com.google.protobuf.GeneratedMessageLite { <fields>; }
