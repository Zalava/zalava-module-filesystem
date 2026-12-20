package org.zalava.modules.filesystem;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;
import org.zalava.api.InvocationContext;
import org.zalava.api.extensions.surfaces.SurfaceAccessPolicy;
import org.zalava.api.extensions.surfaces.SurfaceActionDescriptor;
import org.zalava.api.extensions.surfaces.SurfaceActionField;
import org.zalava.api.extensions.surfaces.SurfaceActionRequest;
import org.zalava.api.extensions.surfaces.SurfaceActionResult;
import org.zalava.api.extensions.surfaces.SurfaceApiVersion;
import org.zalava.api.extensions.surfaces.SurfaceDescriptor;
import org.zalava.api.extensions.surfaces.SurfaceItem;
import org.zalava.api.extensions.surfaces.SurfaceSection;
import org.zalava.api.extensions.surfaces.SurfaceSnapshot;
import org.zalava.api.extensions.surfaces.ZalavaSurfaceExtension;

final class FileSystemSurfaceExtension implements ZalavaSurfaceExtension {

  static final String SURFACE_ID = "roots";
  static final String ACTION_VERIFY_ROOT = "verify-root";
  static final String FIELD_ROOT_ID = "rootId";

  private final Supplier<List<FileSystemRoot>> rootsSupplier;
  private final SurfaceDescriptor descriptor;

  FileSystemSurfaceExtension(Supplier<List<FileSystemRoot>> rootsSupplier) {
    this.rootsSupplier = Objects.requireNonNull(rootsSupplier, "rootsSupplier");
    this.descriptor =
        new SurfaceDescriptor(
            SURFACE_ID,
            SurfaceApiVersion.V1,
            "Configured Filesystem Roots",
            "Inspect active filesystem root scopes and verify root directory availability.",
            SurfaceAccessPolicy.ADMIN_ONLY,
            List.of(
                new SurfaceActionDescriptor(
                    ACTION_VERIFY_ROOT,
                    "Verify root",
                    false,
                    false,
                    List.of(new SurfaceActionField(FIELD_ROOT_ID, "Root ID", "text", true)))));
  }

  @Override
  public SurfaceDescriptor descriptor() {
    return descriptor;
  }

  @Override
  public SurfaceSnapshot render(InvocationContext context) {
    return renderSnapshot("");
  }

  @Override
  public SurfaceActionResult handleAction(SurfaceActionRequest request) {
    if (!ACTION_VERIFY_ROOT.equals(request.actionId())) {
      return SurfaceActionResult.rejected("Unsupported action: " + request.actionId());
    }
    String rawRootId = request.values().get(FIELD_ROOT_ID);
    if (rawRootId == null || rawRootId.isBlank()) {
      return SurfaceActionResult.validationFailed(
          "Root ID is required.", Map.of(FIELD_ROOT_ID, "Select a configured root to verify."));
    }
    String rootId = rawRootId.trim();
    List<FileSystemRoot> roots = activeRoots();
    FileSystemRoot target =
        roots.stream().filter(root -> root.id().equals(rootId)).findFirst().orElse(null);
    if (target == null) {
      return SurfaceActionResult.validationFailed(
          "Unknown filesystem root: " + rootId,
          Map.of(FIELD_ROOT_ID, "No active filesystem root matches this identifier."));
    }
    String statusMessage = verifyRoot(target);
    return SurfaceActionResult.accepted(statusMessage, renderSnapshot(statusMessage));
  }

  private SurfaceSnapshot renderSnapshot(String statusMessage) {
    List<FileSystemRoot> roots = activeRoots();
    long writableCount = roots.stream().filter(FileSystemRoot::writable).count();
    long readOnlyCount = roots.size() - writableCount;

    SurfaceSection overview =
        SurfaceSection.keyValue(
            "Overview",
            List.of(
                SurfaceItem.keyValue("version", "Module version", FileSystemZalavaModule.version()),
                SurfaceItem.keyValue("root-count", "Active roots", String.valueOf(roots.size())),
                SurfaceItem.keyValue(
                    "writable-count", "Writable roots", String.valueOf(writableCount)),
                SurfaceItem.keyValue(
                    "readonly-count", "Read-only roots", String.valueOf(readOnlyCount))));

    SurfaceSection rootsSection;
    if (roots.isEmpty()) {
      rootsSection =
          SurfaceSection.notice(
              "Configured roots",
              "No filesystem roots are currently configured. Add roots under filesystem-root in module configuration.");
    } else {
      List<SurfaceItem> items =
          roots.stream()
              .map(
                  root ->
                      SurfaceItem.actionable(
                          "root-" + root.id(),
                          root.displayName(),
                          root.path().toString(),
                          root.writable() ? "Writable" : "Read-only",
                          ACTION_VERIFY_ROOT,
                          "Verify root",
                          Map.of(FIELD_ROOT_ID, root.id())))
              .toList();
      rootsSection = SurfaceSection.itemList("Configured roots", items);
    }

    return SurfaceSnapshot.builder(descriptor)
        .summary(roots.size() + (roots.size() == 1 ? " configured root" : " configured roots"))
        .statusMessage(statusMessage)
        .addSection(overview)
        .addSection(rootsSection)
        .build();
  }

  private List<FileSystemRoot> activeRoots() {
    List<FileSystemRoot> roots = rootsSupplier.get();
    return roots == null ? List.of() : List.copyOf(roots);
  }

  private static String verifyRoot(FileSystemRoot root) {
    Path path = root.path();
    if (!Files.isDirectory(path)) {
      return "Root "
          + root.displayName()
          + " is unavailable: path does not exist or is not a directory.";
    }
    if (!Files.isReadable(path)) {
      return "Root " + root.displayName() + " exists but is not readable.";
    }
    if (root.writable() && !Files.isWritable(path)) {
      return "Root " + root.displayName() + " is readable, but the path is not writable.";
    }
    return "Root "
        + root.displayName()
        + " is available ("
        + (root.writable() ? "read/write" : "read-only")
        + ").";
  }
}
