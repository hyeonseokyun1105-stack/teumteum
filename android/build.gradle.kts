plugins { id("com.android.application") version "9.5.3" apply false }

// 폴더 이름에 한글이 있으면 일부 도구가 오류를 내므로, 만들어진 파일은 영어 경로에 둔다.
providers.environmentVariable("TEUMTEUM_BUILD_DIR").orNull?.let { base ->
    allprojects { layout.buildDirectory.set(file("$base/${project.name}")) }
}
