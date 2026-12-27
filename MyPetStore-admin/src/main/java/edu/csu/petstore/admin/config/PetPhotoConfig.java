package edu.csu.petstore.admin.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.ResourceHandlerRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.nio.file.Path;

@Configuration
public class PetPhotoConfig implements WebMvcConfigurer {

    private final Path photoDir;

    public PetPhotoConfig(@Value("${mypetstore.photo-dir:}") String photoDir) {
        this.photoDir = resolvePhotoDir(photoDir);
    }

    public Path photoDir() {
        return photoDir;
    }

    static Path resolvePhotoDir(String photoDir) {
        if (photoDir != null && !photoDir.isBlank()) {
            return Path.of(photoDir).toAbsolutePath().normalize();
        }
        return Path.of("..", "shared", "pet-photos").toAbsolutePath().normalize();
    }

    @Override
    public void addResourceHandlers(ResourceHandlerRegistry registry) {
        String location = photoDir.toUri().toString();
        if (!location.endsWith("/")) {
            location = location + "/";
        }
        registry.addResourceHandler("/pet-photos/**").addResourceLocations(location);
    }
}
