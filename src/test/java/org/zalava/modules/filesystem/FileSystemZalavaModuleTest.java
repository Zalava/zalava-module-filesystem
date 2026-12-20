package org.zalava.modules.filesystem;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.zalava.api.InvocationContext;
import org.zalava.api.ZalavaOperationResult;
import org.zalava.api.ZalavaProvider;
import org.zalava.api.ZalavaToolDescriptor;
import org.zalava.api.extensions.surfaces.SurfaceAccessPolicy;
import org.zalava.api.extensions.surfaces.SurfaceActionDescriptor;
import org.zalava.api.extensions.surfaces.SurfaceActionRequest;
import org.zalava.api.extensions.surfaces.SurfaceActionResult;
import org.zalava.api.extensions.surfaces.SurfaceApiVersion;
import org.zalava.api.extensions.surfaces.SurfaceDescriptor;
import org.zalava.api.extensions.surfaces.SurfaceSectionKind;
import org.zalava.api.extensions.surfaces.SurfaceSnapshot;
import org.zalava.api.testing.ConfigFixture;
import org.zalava.api.testing.ModuleContractKit;
import org.zalava.api.testing.ProviderFixture;
import org.zalava.api.testing.SurfaceExtensionFixture;
import tools.jackson.databind.node.JsonNodeFactory;
import tools.jackson.databind.node.ObjectNode;

/**
 * Exercises the real built module JAR at the stable {@code module-api} boundary through the
 * released contract kit. Host-owned resolution, validation, permissions and persistence stay
 * covered by Zalava.
 */
class FileSystemZalavaModuleTest {

  private static final String MODULE_ID = "zalava-module-filesystem";
  private static final String FACTORY_ID = "filesystem-root";
  private static final String PROVIDER_ID = "filesystem-workspace";

  @TempDir Path workspace;

  private ModuleContractKit kit;

  @BeforeEach
  void loadTheBuiltArtifact() {
    Path artifact = Path.of(System.getProperty("module.artifact"));
    String version = System.getProperty("module.version");
    kit = ModuleContractKit.load(artifact, List.of(), MODULE_ID, version);
  }

  @AfterEach
  void closeTheArtifact() throws Exception {
    if (kit != null) {
      kit.close();
    }
  }

  @Test
  void loadsTheModuleFromTheBuiltArtifact() {
    assertThat(kit.module().getClass().getClassLoader()).isNotSameAs(getClass().getClassLoader());
    assertThat(
            kit.module().getClass().getProtectionDomain().getCodeSource().getLocation().toString())
        .endsWith(".jar");
  }

  @Test
  void exposesTheModuleOwnedDescriptorAndConfigurationContract() {
    assertThat(kit.moduleId()).isEqualTo(MODULE_ID);
    assertThat(kit.version()).isEqualTo(System.getProperty("module.version"));

    Map<String, Object> schema = kit.module().configuration().jsonSchema();
    assertThat(schema).containsEntry("type", "object").containsEntry("additionalProperties", false);
    Object properties = schema.get("properties");
    assertThat(properties).isInstanceOf(Map.class);
    assertThat(((Map<?, ?>) properties).containsKey("filesystem-root")).isTrue();
  }

  @Test
  void createsNoProviderUntilHostConfiguresRoots() {
    try (ProviderFixture providers = kit.providers(ConfigFixture.empty())) {
      assertThat(providers.providers()).isEmpty();
    }
  }

  @Test
  void createsTheConfiguredProviderAndDeclaresItsTools() {
    try (ProviderFixture providers = kit.providers(configuration(workspace, true))) {
      ZalavaProvider provider = providers.requireProvider(PROVIDER_ID);

      assertThat(provider.descriptor().moduleId()).isEqualTo(MODULE_ID);
      assertThat(provider.listTools().stream().map(ZalavaToolDescriptor::name))
          .containsExactly("listDirectory", "readFile", "writeFile", "Read", "Write", "Edit");
    }
  }

  @Test
  void writesReadsListsAndReadsResourcesInsideTheRoot() throws Exception {
    try (ProviderFixture providers = kit.providers(configuration(workspace, true))) {
      ZalavaOperationResult write =
          providers.invoke(
              PROVIDER_ID,
              "writeFile",
              new tools.jackson.databind.json.JsonMapper()
                  .convertValue(
                      arguments().put("path", "notes/hello.txt").put("content", "hello sea"),
                      new tools.jackson.core.type.TypeReference<
                          java.util.Map<String, Object>>() {}),
              confirmed());
      assertThat(write.success()).isTrue();

      assertThat(
              content(
                      providers.invoke(
                          PROVIDER_ID,
                          "readFile",
                          new tools.jackson.databind.json.JsonMapper()
                              .convertValue(
                                  arguments().put("path", "notes/hello.txt"),
                                  new tools.jackson.core.type.TypeReference<
                                      java.util.Map<String, Object>>() {})))
                  .get("content"))
          .isEqualTo("hello sea");
      assertThat(
              content(
                      providers.invoke(
                          PROVIDER_ID,
                          "listDirectory",
                          new tools.jackson.databind.json.JsonMapper()
                              .convertValue(
                                  arguments().put("path", "notes"),
                                  new tools.jackson.core.type.TypeReference<
                                      java.util.Map<String, Object>>() {})))
                  .get("entries"))
          .isEqualTo(List.of("hello.txt"));

      ZalavaProvider provider = providers.requireProvider(PROVIDER_ID);
      assertThat(
              content(
                      provider.readResource(
                          "filesystem://workspace/notes/hello.txt", InvocationContext.system()))
                  .get("content"))
          .isEqualTo("hello sea");
    }
  }

  @Test
  void appliesTheReadWriteAndEditCompatibilityTools() throws Exception {
    try (ProviderFixture providers = kit.providers(configuration(workspace, true))) {
      providers.invoke(
          PROVIDER_ID,
          "Write",
          new tools.jackson.databind.json.JsonMapper()
              .convertValue(
                  arguments()
                      .put("file_path", "notes/community.txt")
                      .put("content", "alpha\nbeta\nalpha"),
                  new tools.jackson.core.type.TypeReference<java.util.Map<String, Object>>() {}),
          confirmed());
      Object read =
          content(
                  providers.invoke(
                      PROVIDER_ID,
                      "Read",
                      new tools.jackson.databind.json.JsonMapper()
                          .convertValue(
                              arguments()
                                  .put("file_path", "notes/community.txt")
                                  .put("offset", 2)
                                  .put("limit", 1),
                              new tools.jackson.core.type.TypeReference<
                                  java.util.Map<String, Object>>() {})))
              .get("result");
      providers.invoke(
          PROVIDER_ID,
          "Edit",
          new tools.jackson.databind.json.JsonMapper()
              .convertValue(
                  arguments()
                      .put("file_path", "notes/community.txt")
                      .put("old_string", "alpha")
                      .put("new_string", "changed")
                      .put("replace_all", true),
                  new tools.jackson.core.type.TypeReference<java.util.Map<String, Object>>() {}),
          confirmed());

      assertThat(read.toString()).contains("Showing lines 2-2 of 3");
      assertThat(Files.readString(workspace.resolve("notes/community.txt")))
          .isEqualTo("changed\nbeta\nchanged");
    }
  }

  @Test
  void rejectsTraversalAndSymlinkEscapes() throws Exception {
    try (ProviderFixture providers = kit.providers(configuration(workspace, true))) {
      Path outside = Files.createTempFile("zalava-outside", ".txt");
      Files.writeString(outside, "outside");
      Files.createSymbolicLink(workspace.resolve("outside-link"), outside);

      assertThatThrownBy(
              () ->
                  providers.invoke(
                      PROVIDER_ID,
                      "readFile",
                      new tools.jackson.databind.json.JsonMapper()
                          .convertValue(
                              arguments().put("path", "../outside.txt"),
                              new tools.jackson.core.type.TypeReference<
                                  java.util.Map<String, Object>>() {})))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("escapes provider root");
      assertThatThrownBy(
              () ->
                  providers.invoke(
                      PROVIDER_ID,
                      "readFile",
                      new tools.jackson.databind.json.JsonMapper()
                          .convertValue(
                              arguments().put("path", "outside-link"),
                              new tools.jackson.core.type.TypeReference<
                                  java.util.Map<String, Object>>() {})))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("escapes provider root");
    }
  }

  @Test
  void deniesReadOnlyAndUnconfirmedMutations() throws Exception {
    try (ProviderFixture providers = kit.providers(configuration(workspace, false))) {
      assertThat(providers.tools(PROVIDER_ID).stream().map(ZalavaToolDescriptor::name))
          .containsExactly("listDirectory", "readFile", "Read");
      ZalavaProvider readOnly = providers.requireProvider(PROVIDER_ID);
      assertThatThrownBy(
              () ->
                  readOnly.callTool(
                      "writeFile",
                      new tools.jackson.databind.json.JsonMapper()
                          .convertValue(
                              arguments().put("path", "no.txt").put("content", "no"),
                              new tools.jackson.core.type.TypeReference<
                                  java.util.Map<String, Object>>() {}),
                      confirmed()))
          .isInstanceOf(UnsupportedOperationException.class)
          .hasMessageContaining("read-only");
    }

    try (ProviderFixture providers = kit.providers(configuration(workspace, true))) {
      assertThatThrownBy(
              () ->
                  providers.invoke(
                      PROVIDER_ID,
                      "Write",
                      new tools.jackson.databind.json.JsonMapper()
                          .convertValue(
                              arguments().put("file_path", "no.txt").put("content", "no"),
                              new tools.jackson.core.type.TypeReference<
                                  java.util.Map<String, Object>>() {})))
          .isInstanceOf(IllegalArgumentException.class)
          .hasMessageContaining("requires confirmation");
      assertThat(Files.exists(workspace.resolve("no.txt"))).isFalse();
    }
  }

  @Test
  void declaresRootsSurfaceAndVerifiesConfiguredAndUnconfiguredStates() {
    SurfaceExtensionFixture surfaces = kit.surfaces();
    assertThat(surfaces.descriptors()).hasSize(1);
    SurfaceDescriptor descriptor = surfaces.descriptors().getFirst();
    assertThat(descriptor.surfaceId()).isEqualTo("roots");
    assertThat(descriptor.apiVersion()).isEqualTo(SurfaceApiVersion.V1);
    assertThat(descriptor.accessPolicy()).isEqualTo(SurfaceAccessPolicy.ADMIN_ONLY);
    assertThat(descriptor.actions().stream().map(SurfaceActionDescriptor::actionId))
        .containsExactly("verify-root");

    InvocationContext admin = new InvocationContext("admin", true, Map.of());

    SurfaceSnapshot unconfigured = surfaces.render("roots", admin);
    assertThat(unconfigured.summary()).isEqualTo("0 configured roots");
    assertThat(unconfigured.sections()).hasSize(2);
    assertThat(unconfigured.sections().get(0).kind()).isEqualTo(SurfaceSectionKind.KEY_VALUE);
    assertThat(unconfigured.sections().get(1).kind()).isEqualTo(SurfaceSectionKind.NOTICE);

    try (ProviderFixture ignored = kit.providers(configuration(workspace, true))) {
      SurfaceSnapshot configured = surfaces.render("roots", admin);
      assertThat(configured.summary()).isEqualTo("1 configured root");
      assertThat(configured.sections().get(1).kind()).isEqualTo(SurfaceSectionKind.ITEM_LIST);
      assertThat(configured.sections().get(1).items()).hasSize(1);
      assertThat(configured.sections().get(1).items().getFirst().badge()).isEqualTo("Writable");
      assertThat(configured.sections().get(1).items().getFirst().actionId())
          .isEqualTo("verify-root");

      SurfaceActionResult verified =
          surfaces.invokeAction("roots", "verify-root", Map.of("rootId", "workspace"), admin);
      assertThat(verified.status()).isEqualTo(SurfaceActionResult.Status.ACCEPTED);
      assertThat(verified.message()).contains("available").contains("read/write");
      assertThat(verified.updatedSnapshot().statusMessage()).isEqualTo(verified.message());

      SurfaceActionResult blank =
          surfaces.invokeAction("roots", "verify-root", Map.of("rootId", " "), admin);
      assertThat(blank.status()).isEqualTo(SurfaceActionResult.Status.VALIDATION_FAILED);
      assertThat(blank.fieldErrors()).containsKey("rootId");

      SurfaceActionResult missing = surfaces.invokeAction("roots", "verify-root", Map.of(), admin);
      assertThat(missing.status()).isEqualTo(SurfaceActionResult.Status.VALIDATION_FAILED);
      assertThat(missing.fieldErrors()).containsKey("rootId");

      SurfaceActionResult unknown =
          surfaces.invokeAction("roots", "verify-root", Map.of("rootId", "../etc"), admin);
      assertThat(unknown.status()).isEqualTo(SurfaceActionResult.Status.VALIDATION_FAILED);
      assertThat(unknown.fieldErrors()).containsKey("rootId");
    }

    try (ProviderFixture ignored = kit.providers(configuration(workspace, false))) {
      SurfaceSnapshot readOnly = surfaces.render("roots", admin);
      assertThat(readOnly.sections().get(1).items().getFirst().badge()).isEqualTo("Read-only");
      SurfaceActionResult verifiedReadOnly =
          surfaces.invokeAction("roots", "verify-root", Map.of("rootId", "workspace"), admin);
      assertThat(verifiedReadOnly.status()).isEqualTo(SurfaceActionResult.Status.ACCEPTED);
      assertThat(verifiedReadOnly.message()).contains("available").contains("read-only");
    }

    assertThatThrownBy(() -> surfaces.invokeAction("roots", "undeclared", Map.of(), admin))
        .isInstanceOf(IllegalArgumentException.class)
        .hasMessageContaining("undeclared");

    SurfaceActionResult directRejected =
        kit.module()
            .surfaceExtensions()
            .getFirst()
            .handleAction(new SurfaceActionRequest("roots", "undeclared", Map.of(), admin));
    assertThat(directRejected.status()).isEqualTo(SurfaceActionResult.Status.REJECTED);
  }

  private static ConfigFixture configuration(Path root, boolean writable) {
    return ConfigFixture.empty()
        .factoryConfiguration(
            MODULE_ID,
            FACTORY_ID,
            Map.of(
                "roots",
                List.of(
                    Map.of(
                        "id",
                        "workspace",
                        "displayName",
                        "Workspace Filesystem",
                        "path",
                        root.toString(),
                        "writable",
                        writable))));
  }

  private static ObjectNode arguments() {
    return JsonNodeFactory.instance.objectNode();
  }

  private static InvocationContext confirmed() {
    return new InvocationContext("test", true, Map.of());
  }

  @SuppressWarnings("unchecked")
  private static Map<String, Object> content(ZalavaOperationResult result) {
    return (Map<String, Object>) result.content();
  }
}
