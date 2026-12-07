plugins { id("com.android.library") }
android { namespace="nl.tader.email"; compileSdk=36
 defaultConfig { minSdk=27;  }
 testOptions { unitTests { isIncludeAndroidResources=true; all { it.testLogging.showStandardStreams=true } } }
 compileOptions { sourceCompatibility=JavaVersion.VERSION_17; targetCompatibility=JavaVersion.VERSION_17 }
 
}
dependencies { implementation(project(":toolkit"));implementation(project(":network"));testImplementation("junit:junit:4.13.2");testImplementation("org.robolectric:robolectric:4.17"); }
