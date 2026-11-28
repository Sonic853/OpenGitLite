package com.Sonic853.OpenGit.gradle;

import com.android.build.api.artifact.ArtifactTransformationRequest;
import java.io.File;
import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import javax.inject.Inject;
import org.gradle.api.DefaultTask;
import org.gradle.api.file.DirectoryProperty;
import org.gradle.api.file.RegularFileProperty;
import org.gradle.api.provider.Property;
import org.gradle.api.tasks.InputDirectory;
import org.gradle.api.tasks.InputFile;
import org.gradle.api.tasks.Internal;
import org.gradle.api.tasks.OutputDirectory;
import org.gradle.api.tasks.PathSensitive;
import org.gradle.api.tasks.PathSensitivity;
import org.gradle.api.tasks.TaskAction;
import org.gradle.process.ExecOperations;
import org.gradle.work.DisableCachingByDefault;

/** Replaces the local release APK artifact with the verified, signed APK. */
@DisableCachingByDefault(because = "Signing is specific to this Windows account")
public abstract class SignLocalApk extends DefaultTask {
    @InputDirectory @PathSensitive(PathSensitivity.RELATIVE) public abstract DirectoryProperty getInputDirectory();
    @OutputDirectory public abstract DirectoryProperty getOutputDirectory();
    @InputFile @PathSensitive(PathSensitivity.NONE) public abstract RegularFileProperty getKeyStore();
    @InputFile @PathSensitive(PathSensitivity.NONE) public abstract RegularFileProperty getProtectedPassword();
    @InputFile @PathSensitive(PathSensitivity.NONE) public abstract RegularFileProperty getSigningScript();
    @InputFile @PathSensitive(PathSensitivity.NONE) public abstract RegularFileProperty getApkSigner();
    @Internal public abstract Property<ArtifactTransformationRequest<SignLocalApk>> getTransformation();
    @Inject protected abstract ExecOperations getExecOperations();

    @TaskAction
    public void sign() throws IOException {
        Path directory = getOutputDirectory().get().getAsFile().toPath();
        Files.createDirectories(directory);
        getTransformation().get().submit(this, artifact -> {
            StringBuilder name = new StringBuilder("OpenGitLite-").append(artifact.getVersionName());
            artifact.getFilters().forEach(filter -> name.append('-').append(filter.getIdentifier()));
            Path output = directory.resolve(name + ".apk");
            try {
                Path staging = Files.createTempFile(directory, ".sign-", ".apk");
                try {
                    getExecOperations().exec(exec -> exec.commandLine("powershell.exe", "-NoProfile", "-NonInteractive",
                            "-ExecutionPolicy", "Bypass", "-File", getSigningScript().get().getAsFile(),
                            "-Java", new File(System.getProperty("java.home"), "bin/java.exe"),
                            "-ApkSigner", getApkSigner().get().getAsFile(), "-KeyStore", getKeyStore().get().getAsFile(),
                            "-PasswordFile", getProtectedPassword().get().getAsFile(),
                            "-InputApk", artifact.getOutputFile(), "-OutputApk", staging.toString()));
                    Files.move(staging, output, StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
                } finally {
                    Files.deleteIfExists(staging);
                }
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            return output.toFile();
        });
    }
}
