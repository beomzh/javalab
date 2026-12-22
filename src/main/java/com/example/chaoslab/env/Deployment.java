package com.example.chaoslab.env;

/** 앱이 실행된 형태. */
public enum Deployment {
    IDE, JAR, EXECUTABLE_WAR, EXTERNAL_WAS;

    /** 외장 WAS로 시작했을 때 ChaosLabApplication이 설정하는 내부 속성. */
    public static final String PROPERTY = "chaos.internal.deployment";

    static Deployment detect(String declared, String classPath) {
        if (EXTERNAL_WAS.name().equals(declared)) {
            return EXTERNAL_WAS;
        }
        // java -jar로 실행하면 class path가 그 파일 하나뿐이다
        String path = classPath == null ? "" : classPath.toLowerCase(java.util.Locale.ROOT);
        if (!path.contains(java.io.File.pathSeparator)) {
            if (path.endsWith(".jar")) {
                return JAR;
            }
            if (path.endsWith(".war")) {
                return EXECUTABLE_WAR;
            }
        }
        return IDE;
    }
}
