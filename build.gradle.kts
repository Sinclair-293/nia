// 빌드 도구가 끌어오는 라이브러리 중 알려진 취약점이 고쳐진 버전. 앱에는 들어가지 않는다.
buildscript {
    configurations.classpath {
        resolutionStrategy.eachDependency {
            when {
                requested.group == "io.netty" && requested.name != "netty-tcnative-classes" -> useVersion("4.1.142.Final")
                requested.group == "org.bouncycastle" -> useVersion("1.87")
                requested.name == "jose4j" -> useVersion("0.9.6")
                requested.name == "commons-compress" -> useVersion("1.28.0")
                requested.name == "jdom2" -> useVersion("2.0.6.1")
                requested.name == "guava" -> useVersion("33.8.0-jre")
            }
        }
    }
}

plugins {
    id("com.android.application") version "8.13.2" apply false
    id("org.jetbrains.kotlin.android") version "2.4.21" apply false
    id("org.jetbrains.kotlin.plugin.compose") version "2.4.21" apply false
}
