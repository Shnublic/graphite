plugins { id("com.android.application") version "9.2.1" }

android {
    if(project.hasProperty("viewQA")) {
        sourceSets.getByName("test").kotlin.srcDir("../qa/views")
        testOptions.unitTests.isIncludeAndroidResources=true
    }
    namespace = "io.github.shnublic.grafit"
    compileSdk = 37
    defaultConfig {
        applicationId = "io.github.shnublic.grafit"
        minSdk = 35
        targetSdk = 36
        versionCode = 18
        versionName = "1.0.1"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
}

dependencies {
    if(project.hasProperty("viewQA")) testImplementation("org.robolectric:robolectric:4.16.1")
    val ink = "1.1.0-alpha14"
    listOf("authoring", "brush", "geometry", "rendering", "strokes").forEach {
        implementation("androidx.ink:ink-$it:$ink")
    }
    implementation("androidx.input:input-motionprediction:1.0.1")
    testImplementation("junit:junit:4.13.2")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("junit:junit:4.13.2")
}
