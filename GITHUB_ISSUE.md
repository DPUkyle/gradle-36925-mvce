# GitHub Issue Draft

**File against**: `gradle/gradle`
**Related to**: #27061, #27163

---

## Title

```
@CompileClasspath + @Incremental + @InputDirectory: ClasspathCompareStrategy positional scan
reports phantom REMOVED+ADDED for unmodified class files when a new file is alphabetically inserted
```

---

## Body

### Problem

When a task uses `@CompileClasspath @Incremental` on a directory input (an `@InputDirectory` or a
`FileCollection` backed by a directory), `InputChanges.getFileChanges()` reports spurious
`REMOVED` + `ADDED` events for class files that were **never touched** by the upstream compile
task — whenever a new class file is added that sorts alphabetically before existing files.

This is a correctness bug in `ClasspathCompareStrategy`. It is designed for ordered JAR
classpath lists, where positional comparison is meaningful. For directory inputs, the fingerprint
entries are sorted by relative path (alphabetical). Inserting a new entry mid-list shifts all
subsequent entries, causing a phase-shift that manifests as phantom REMOVED+ADDED pairs.

### Steps to Reproduce

(MVCE below)

1. Project has 1 source file: `demo/Zebra.java` → produces `demo/Zebra.class`
2. Task `trackClassChanges` uses `@CompileClasspath @Incremental @InputDirectory` on the Java
   classes directory — mimicking how `GosuCompile` in the `gradle-gosu-plugin` tracks Java
   class changes to drive incremental Gosu compilation.
3. Run clean build: `./gradlew clean trackClassChanges`
   - Output: `tracker: non-incremental execution (full rebuild)` ✓
4. Add `demo/Aardvark.java` (sorts before `Zebra` alphabetically)
5. Run incremental build: `./gradlew trackClassChanges`

**Actual output**:
```
tracker change: REMOVED Zebra.class     ← Zebra was NEVER recompiled (timestamp unchanged)
tracker change: ADDED Aardvark.class    ← correct
tracker change: ADDED Zebra.class       ← false positive: Zebra already existed
tracker: javaClassesDir changes summary: added=2 modified=0 removed=1
```

**Expected output**:
```
tracker change: ADDED Aardvark.class    ← only the genuinely new class
tracker: javaClassesDir changes summary: added=1 modified=0 removed=0
```

### Timestamp Evidence

`Zebra.class` modification time is **identical** before and after `compileJava`. The incremental
Java compiler only compiled `Aardvark.java`. `Zebra.class` was never touched. The REMOVED+ADDED
is entirely an artifact of `ClasspathCompareStrategy`.

### Root Cause

`ClasspathCompareStrategy` maintains two sorted iterators and advances through both lists
positionally. For JAR inputs, each JAR is a single opaque entry (empty normalized path) — this
makes positional comparison correct and stable. For directory inputs,
`ClasspathFingerprintingStrategy` emits one entry per class file, keyed by relative path
(e.g., `demo/Zebra.class`). The entries are naturally alphabetically ordered.

When `demo/Aardvark.class` (A < Z) is inserted at position 0:

| Position | Before (old snapshot) | After (new snapshot)  |
|----------|-----------------------|-----------------------|
| 0        | `demo/Zebra.class`    | `demo/Aardvark.class` |
| 1        | *(end)*               | `demo/Zebra.class`    |

`ClasspathCompareStrategy` compares pos-0 vs pos-0 (Zebra ≠ Aardvark → mismatch),
then sees Zebra at pos-1 of the new snapshot with no counterpart in the old → emits ADDED.

### Suggested Fix

`ClasspathCompareStrategy` should detect when it is processing directory entries (entries with
non-empty normalized relative paths, i.e., not JAR-level opaque entries) and switch to
**unordered set-difference** (the strategy used by `NormalizedPathFingerprintCompareStrategy`)
for those entries. This would produce correct per-file ADDED/REMOVED events regardless of
insertion order.

Alternatively, the `@CompileClasspath` annotation could document that it does not support
`@InputDirectory` inputs with per-file incremental change tracking, and Gradle could emit a
warning or error when the combination is used.

### MVCE

<details>
<summary>buildSrc/src/main/java/com/example/ClassChangeTrackerPlugin.java</summary>

```java
package com.example;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.compile.JavaCompile;

public class ClassChangeTrackerPlugin implements Plugin<Project> {
    @Override
    public void apply(Project project) {
        project.getPlugins().apply("java");

        project.getTasks().register("trackClassChanges", ClassChangeTrackerTask.class, task -> {
            task.setDescription("Tracks changes in javaClassesDir (mimics GosuCompile behaviour)");

            JavaPluginExtension java = project.getExtensions().getByType(JavaPluginExtension.class);
            SourceSet main = java.getSourceSets().getByName(SourceSet.MAIN_SOURCE_SET_NAME);
            JavaCompile compileJava = (JavaCompile) project.getTasks().getByName("compileJava");

            task.getJavaClassesDir().set(
                project.getLayout().dir(project.provider(() ->
                    compileJava.getDestinationDirectory().get().getAsFile())));
            task.getOutputFile().set(
                project.getLayout().getBuildDirectory().file("tracker/result.txt"));
            task.dependsOn(compileJava);
        });
    }
}
```
</details>

<details>
<summary>buildSrc/src/main/java/com/example/ClassChangeTrackerTask.java</summary>

```java
package com.example;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileType;
import org.gradle.api.tasks.*;
import org.gradle.work.ChangeType;
import org.gradle.work.FileChange;
import org.gradle.work.Incremental;
import org.gradle.work.InputChanges;

@CacheableTask
public abstract class ClassChangeTrackerTask extends DefaultTask {

    @Incremental
    @CompileClasspath
    @InputDirectory
    public abstract DirectoryProperty getJavaClassesDir();

    @OutputFile
    public abstract org.gradle.api.file.RegularFileProperty getOutputFile();

    @TaskAction
    public void execute(InputChanges inputChanges) throws java.io.IOException {
        if (!inputChanges.isIncremental()) {
            System.out.println("tracker: non-incremental execution (full rebuild)");
            getOutputFile().get().getAsFile().getParentFile().mkdirs();
            java.nio.file.Files.writeString(getOutputFile().get().getAsFile().toPath(), "full\n");
            return;
        }

        int added = 0, modified = 0, removed = 0;
        for (FileChange change : inputChanges.getFileChanges(getJavaClassesDir())) {
            if (change.getFileType() == FileType.DIRECTORY) continue;
            System.out.println("  tracker change: " + change.getChangeType() + " " + change.getFile().getName());
            switch (change.getChangeType()) {
                case ADDED:    added++;    break;
                case MODIFIED: modified++; break;
                case REMOVED:  removed++;  break;
            }
        }

        String summary = String.format(
            "tracker: javaClassesDir changes summary: added=%d modified=%d removed=%d",
            added, modified, removed);
        System.out.println(summary);
        getOutputFile().get().getAsFile().getParentFile().mkdirs();
        java.nio.file.Files.writeString(getOutputFile().get().getAsFile().toPath(), summary + "\n");
    }
}
```
</details>

<details>
<summary>build.gradle</summary>

```groovy
plugins {
    id 'com.example.class-change-tracker'
}

java {
    toolchain {
        languageVersion = JavaLanguageVersion.of(21)
    }
}

compileJava {
    options.incremental = true
}
```
</details>

<details>
<summary>src/main/java/demo/Zebra.java (pre-existing)</summary>

```java
package demo;
public class Zebra {}
```
</details>

<details>
<summary>src/main/java/demo/Aardvark.java (added in step 4)</summary>

```java
package demo;
public class Aardvark {}
```
</details>

### Related Issues

- #27061 — `getFileChanges` reports incorrect change types for classpath inputs
- #27163 — `ClasspathCompareStrategy` incorrect results for directory inputs

### Environment

- Gradle 8.6
- Java 21
- `gradle-gosu-plugin` (`GosuCompile` task uses `@CompileClasspath @Incremental` on a directory
  of generated Java class files to drive incremental Gosu compilation — this cascade causes
  ~1534 unnecessary Gosu source recompilations when any new Java class is added to a package)
