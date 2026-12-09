package net.minecraftforge.gradle.tasks.abstractutil;

import groovy.lang.Closure;
import net.minecraftforge.gradle.FileUtils;
import net.minecraftforge.gradle.common.Constants;
import org.gradle.api.DefaultTask;
import org.gradle.api.tasks.*;

import java.io.File;
import java.io.IOException;
import java.net.*;

@UntrackedTask(because = "Downloads files from external URLs")
public class EtagDownloadTask extends DefaultTask {
    Object uri;
    Object file;
    boolean dieWithError;

    @TaskAction
    public void doTask() throws IOException, URISyntaxException {
        URI uri = getUri();
        File outFile = getFile();
        File etagFile = getProject().file(getFile().getPath() + ".etag");

        // ensure folder exists
        outFile.getParentFile().mkdirs();

        String etag;
        if (etagFile.exists()) {
            etag = FileUtils.readString(etagFile);
        } else {
            etag = "";
        }

        try {
            int status = EtagDownload.fetch(uri.toURL(), outFile, etag, Constants.USER_AGENT);
            switch (status) {
                case 404:
                    error(uri + "  404'ed!");
                    break;
                case 304:
                    setDidWork(false);
                    break;
                case 200:
                    break;
                default:
                    error("Unexpected reponse " + status + " from " + uri);
                    break;
            }
        } catch (Throwable e) {
            error(e.getLocalizedMessage());
        }
    }

    private void error(String error) {
        if (dieWithError) {
            throw new RuntimeException(error);
        } else {
            getLogger().error(error);
        }
    }

    @Deprecated
    @Internal
    public URL getUrl() throws MalformedURLException {
        try {
            return getUri().toURL();
        } catch (URISyntaxException e) {
            throw new RuntimeException(e);
        }
    }

    @Deprecated
    public void setUrl(Object url) {
        this.setUri(url);
    }

    @Input
    public URI getUri() throws URISyntaxException {
        while (uri instanceof Closure<?>) {
            uri = ((Closure<?>) uri).call();
        }

        return new URI(uri.toString());
    }

    public void setUri(Object url) {
        this.uri = url;
    }

    @OutputFile
    public File getFile() {
        return getProject().file(file);
    }

    public void setFile(Object file) {
        this.file = file;
    }

    @Input
    public boolean isDieWithError() {
        return dieWithError;
    }

    public void setDieWithError(boolean dieWithError) {
        this.dieWithError = dieWithError;
    }
}
