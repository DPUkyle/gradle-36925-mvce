package com.example;

import org.gradle.api.Plugin;
import org.gradle.api.Project;
import org.gradle.api.plugins.JavaPluginExtension;
import org.gradle.api.tasks.SourceSet;
import org.gradle.api.tasks.TaskProvider;
import org.gradle.api.tasks.compile.JavaCompile;

public class ClassChangeTrackerPlugin implements Plugin<Project> {
    @Override
    public void apply(Project project) {
        project.getPlugins().apply("java");

        JavaPluginExtension java = project.getExtensions().getByType(JavaPluginExtension.class);
        SourceSet main = java.getSourceSets().getByName(SourceSet.MAIN_SOURCE_SET_NAME);
        TaskProvider<JavaCompile> compileJava = project.getTasks().named(main.getCompileJavaTaskName(), JavaCompile.class);

        project.getTasks().register("trackClassChanges", ClassChangeTrackerTask.class, task -> {
            task.setDescription("Tracks changes in javaClassesDir");

            task.getJavaClassesDir().set(
                project.getLayout().dir(project.provider(() ->
                    compileJava.get().getDestinationDirectory().getAsFile().get())));
            task.getOutputFile().set(
                project.getLayout().getBuildDirectory().file("tracker/result.txt"));
            task.dependsOn(compileJava);
        });
    }
}
