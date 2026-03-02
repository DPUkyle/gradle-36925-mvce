package com.example;

import org.gradle.api.DefaultTask;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.FileType;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.tasks.*;
import org.gradle.work.FileChange;
import org.gradle.work.Incremental;
import org.gradle.work.InputChanges;

import java.nio.file.Files;

@CacheableTask
public abstract class ClassChangeTrackerTask extends DefaultTask {

    @Incremental
    @CompileClasspath
    @InputDirectory
    public abstract DirectoryProperty getJavaClassesDir();

    @OutputFile
    public abstract RegularFileProperty getOutputFile();

    @TaskAction
    public void execute(InputChanges inputChanges) throws java.io.IOException {
        if (!inputChanges.isIncremental()) {
            getLogger().lifecycle("tracker: non-incremental execution (full rebuild)");
            getOutputFile().get().getAsFile().getParentFile().mkdirs();
            Files.writeString(getOutputFile().get().getAsFile().toPath(), "full\n");
            return;
        }

        int added = 0, modified = 0, removed = 0;
        for (FileChange change : inputChanges.getFileChanges(getJavaClassesDir())) {
            if (change.getFileType() == FileType.DIRECTORY) continue;
            getLogger().lifecycle("  tracker change: " + change.getChangeType() + " " + change.getFile().getName());
            switch (change.getChangeType()) {
                case ADDED:    added++;    break;
                case MODIFIED: modified++; break;
                case REMOVED:  removed++;  break;
            }
        }

        String summary = String.format(
            "tracker: javaClassesDir changes summary: added=%d modified=%d removed=%d",
            added, modified, removed);
        getLogger().lifecycle(summary);
        getOutputFile().get().getAsFile().getParentFile().mkdirs();
        Files.writeString(getOutputFile().get().getAsFile().toPath(), summary + "\n");
    }
}
