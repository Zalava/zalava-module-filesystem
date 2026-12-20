package org.zalava.modules.filesystem;

import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.atomic.AtomicReference;
import org.zalava.api.ModuleConfigurationDescriptor;
import org.zalava.api.ModuleDescriptor;
import org.zalava.api.ProviderFactory;
import org.zalava.api.ZalavaModule;
import org.zalava.api.extensions.surfaces.ZalavaSurfaceExtension;

/** Service-loaded Zalava module for provider-scoped filesystem access. */
public final class FileSystemZalavaModule implements ZalavaModule {

  public static final String MODULE_ID = "zalava-module-filesystem";

  private final AtomicReference<List<FileSystemRoot>> activeRoots =
      new AtomicReference<>(List.of());
  private final List<ProviderFactory> providerFactories =
      List.of(new FileSystemProviderFactory(activeRoots::set));
  private final List<ZalavaSurfaceExtension> surfaceExtensions =
      List.of(new FileSystemSurfaceExtension(activeRoots::get));

  @Override
  public ModuleDescriptor descriptor() {
    return new ModuleDescriptor(
        MODULE_ID,
        version(),
        "Scoped Filesystem",
        "Zalava filesystem providers constrained to configured roots.");
  }

  @Override
  public List<ProviderFactory> providerFactories() {
    return providerFactories;
  }

  @Override
  public List<ZalavaSurfaceExtension> surfaceExtensions() {
    return surfaceExtensions;
  }

  @Override
  public ModuleConfigurationDescriptor configuration() {
    return new ModuleConfigurationDescriptor(
        Map.of(
            "type",
            "object",
            "additionalProperties",
            false,
            "properties",
            Map.of(
                "filesystem-root",
                Map.of(
                    "type",
                    "object",
                    "additionalProperties",
                    false,
                    "required",
                    List.of("roots"),
                    "properties",
                    Map.of(
                        "roots",
                        Map.of(
                            "type",
                            "array",
                            "minItems",
                            1,
                            "items",
                            Map.of(
                                "type",
                                "object",
                                "additionalProperties",
                                false,
                                "required",
                                List.of("id", "displayName", "path", "writable"),
                                "properties",
                                Map.of(
                                    "id", Map.of("type", "string", "minLength", 1),
                                    "displayName", Map.of("type", "string", "minLength", 1),
                                    "path", Map.of("type", "string", "minLength", 1),
                                    "writable", Map.of("type", "boolean")))))))));
  }

  static String version() {
    Properties properties = new Properties();
    try (InputStream input =
        FileSystemZalavaModule.class.getResourceAsStream("/module.properties")) {
      if (input == null) {
        throw new IllegalStateException("Missing module version metadata");
      }
      properties.load(input);
      return properties.getProperty("module.version");
    } catch (IOException exception) {
      throw new IllegalStateException("Could not read module version metadata", exception);
    }
  }
}
