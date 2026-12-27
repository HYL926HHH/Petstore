package com.mypetstore.catalog;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.regex.Pattern;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.core.io.ResourceLoader;
import org.springframework.stereotype.Component;

@Component
public class CatalogImageResolver {
    private static final String PLACEHOLDER = "/images/logo.png";
    private static final Pattern SITE_IMAGE = Pattern.compile(
            "images/(?:[a-zA-Z0-9_-]+/)*[a-zA-Z0-9_.-]+\\.(?:jpe?g|png|gif|svg|webp)", Pattern.CASE_INSENSITIVE);
    private static final Pattern PET_PHOTO = Pattern.compile(
            "pet-photos/[a-zA-Z0-9_.-]+\\.(?:jpe?g|png|gif|webp)", Pattern.CASE_INSENSITIVE);

    private final ResourceLoader resources;
    private final Path photoDir;

    public CatalogImageResolver(ResourceLoader resources,
                                @Value("${mypetstore.photo-dir:}") String photoDir) {
        this.resources = resources;
        this.photoDir = resolvePhotoDir(photoDir);
    }

    public String resolve(String path) {
        if (path != null && SITE_IMAGE.matcher(path).matches()
                && resources.getResource("classpath:/static/" + path).isReadable()) {
            return "/" + path;
        }
        if (path != null && PET_PHOTO.matcher(path).matches()) {
            Path file = photoDir.resolve(path.substring("pet-photos/".length())).normalize();
            if (file.startsWith(photoDir) && Files.isRegularFile(file)) {
                return "/" + path;
            }
        }
        return PLACEHOLDER;
    }

    static Path resolvePhotoDir(String photoDir) {
        if (photoDir != null && !photoDir.isBlank()) {
            return Path.of(photoDir).toAbsolutePath().normalize();
        }
        return Path.of("..", "shared", "pet-photos").toAbsolutePath().normalize();
    }
}
