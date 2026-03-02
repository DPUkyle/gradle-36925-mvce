## gradle/gradle#36925 reproducer

Run `bash scripts/reproduce.sh` to automate the below scenario.

1. Project has 1 source file: `demo/Zebra.java` → produces `demo/Zebra.class`
2. Task `trackClassChanges` uses `@CompileClasspath @Incremental @InputDirectory` on the compileJava task's classes output directory.
3. Run clean build: `./gradlew clean trackClassChanges`
    - Output: `tracker: non-incremental execution (full rebuild)` ✓
4. Add `demo/Aardvark.java` (sorts before `Zebra` alphabetically)
5. Run incremental build: `./gradlew trackClassChanges`