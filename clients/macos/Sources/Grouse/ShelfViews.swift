import SwiftUI
import GrouseCore

/// The chat's artifacts shelf (gh#123): every file and image its transcript carries,
/// one list, with Fetch for server-shared files. The CORE derives it from the rows
/// (`Core.artifacts(sessionId:)`), so it is a view over the chat, never a second store.
struct ArtifactsSheet: View {
    @EnvironmentObject private var bridge: CoreBridge
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let items = bridge.artifacts()
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text("Files and images").font(.headline)
                Spacer()
                Button("Done") { dismiss() }
                    .keyboardShortcut(.cancelAction)
            }
            .padding(14)
            Divider()
            if items.isEmpty {
                Text("No files or images in this chat yet.")
                    .foregroundStyle(.secondary)
                    .frame(maxWidth: .infinity, maxHeight: .infinity)
            } else {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 0) {
                        ForEach(Array(items.enumerated()), id: \.offset) { pair in
                            ArtifactRow(artifact: pair.element)
                            Divider()
                        }
                    }
                }
            }
        }
        .frame(width: 480, height: 380)
    }
}

private struct ArtifactRow: View {
    @EnvironmentObject private var bridge: CoreBridge
    let artifact: Artifact

    private var transfer: FileTransfer? { bridge.transfer(forPath: artifact.path) }

    var body: some View {
        HStack(spacing: 10) {
            Image(systemName: artifact.kind == "image" ? "photo" : "doc")
                .foregroundStyle(.secondary)
            VStack(alignment: .leading, spacing: 2) {
                Text(artifact.name.isEmpty ? "file" : artifact.name).font(.callout)
                Text(subtitle).font(.caption).foregroundStyle(.secondary)
            }
            Spacer()
            if artifact.kind == "image" {
                Text("Image").font(.caption).foregroundStyle(.secondary)
            } else if let transfer, transfer.state == "saved", !transfer.localPath.isEmpty {
                Button("Open") { bridge.openFile(path: transfer.localPath) }
            } else if transfer?.state == "downloading" {
                ProgressView().controlSize(.small)
            } else if !artifact.path.isEmpty && !artifact.sha256.isEmpty {
                Button("Fetch") { bridge.fetchArtifact(artifact) }
            }
        }
        .padding(.horizontal, 14)
        .padding(.vertical, 8)
    }

    private var subtitle: String {
        var parts: [String] = []
        if !artifact.mime.isEmpty { parts.append(artifact.mime) }
        if artifact.bytes > 0 {
            parts.append(ByteCountFormatter.string(fromByteCount: Int64(clamping: artifact.bytes),
                                                   countStyle: .file))
        }
        return parts.isEmpty ? artifact.kind : parts.joined(separator: " · ")
    }
}

/// Saved recipes as one-tap starts (gh#124). Picking one starts a new chat with that
/// recipe id; the server mints the session (parameters, if any, arrive as the usual form).
struct PresetsSheet: View {
    @EnvironmentObject private var bridge: CoreBridge
    let onPick: (String) -> Void
    @Environment(\.dismiss) private var dismiss

    var body: some View {
        let presets = bridge.recipes
        VStack(alignment: .leading, spacing: 0) {
            HStack {
                Text("Presets").font(.headline)
                Spacer()
                Button("Close") { dismiss() }
                    .keyboardShortcut(.cancelAction)
            }
            .padding(14)
            Divider()
            if presets.isEmpty {
                Text("No recipe presets on the server yet — save a recipe in Goose.")
                    .foregroundStyle(.secondary)
                    .padding(20)
            } else {
                ScrollView {
                    LazyVStack(alignment: .leading, spacing: 0) {
                        ForEach(presets) { preset in
                            Button {
                                onPick(preset.id)
                            } label: {
                                VStack(alignment: .leading, spacing: 2) {
                                    Text(preset.title).font(.callout)
                                    if !preset.description.isEmpty {
                                        Text(preset.description)
                                            .font(.caption)
                                            .foregroundStyle(.secondary)
                                    }
                                }
                                .frame(maxWidth: .infinity, alignment: .leading)
                                .contentShape(Rectangle())
                            }
                            .buttonStyle(.plain)
                            .padding(.horizontal, 14)
                            .padding(.vertical, 8)
                            Divider()
                        }
                    }
                }
            }
        }
        .frame(width: 420, height: 380)
        .onAppear { bridge.refreshRecipes() }
    }
}
