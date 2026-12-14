import AppKit
import Foundation
import UniformTypeIdentifiers

// What goes with a message. Images go INLINE as prompt image blocks, so the model sees
// them, exactly as the phone (`PromptBlock.Image`) and the desktop (`"Image"`) send
// them. Every other file goes through the core's upload (`sendPromptWithPaths`) and is
// linked after the text. A pasted screenshot is written to a file first, so the composer
// keeps one list of URLs.

enum Attachments {
    /// Formats the model takes as-is. Anything else that is still an image (HEIC, TIFF,
    /// BMP) is re-encoded as JPEG.
    static let inlineTypes: [String: String] = [
        "png": "image/png", "jpg": "image/jpeg", "jpeg": "image/jpeg",
        "gif": "image/gif", "webp": "image/webp",
    ]
    static let convertibleTypes: Set<String> = ["heic", "heif", "tif", "tiff", "bmp"]
    /// Past either limit an image is downscaled and re-encoded: the API refuses images
    /// over 5 MB, and a long edge past ~2000 px is resized by the model anyway.
    static let maxBytes = 3_750_000
    static let maxEdge: CGFloat = 2000

    static func isImage(_ url: URL) -> Bool {
        let ext = url.pathExtension.lowercased()
        return inlineTypes[ext] != nil || convertibleTypes.contains(ext)
    }

    /// Split the composer's files: images become image blocks, the rest stay paths. An
    /// image that cannot be read is sent as a file instead, so nothing is dropped.
    static func split(_ urls: [URL]) -> (images: [(mime: String, base64: String)], paths: [String]) {
        var images: [(mime: String, base64: String)] = []
        var paths: [String] = []
        for url in urls {
            if isImage(url), let block = imageBlock(url) {
                images.append(block)
            } else {
                paths.append(url.path)
            }
        }
        return (images, paths)
    }

    /// The image as a prompt block: the original bytes when they are a format the model
    /// takes and within the limits, otherwise a downscaled JPEG.
    static func imageBlock(_ url: URL) -> (mime: String, base64: String)? {
        guard let data = try? Data(contentsOf: url) else {
            NSLog("grouse.attach: cannot read %@", url.path)
            return nil
        }
        let ext = url.pathExtension.lowercased()
        if let mime = inlineTypes[ext], data.count <= maxBytes,
           let rep = NSBitmapImageRep(data: data),
           CGFloat(max(rep.pixelsWide, rep.pixelsHigh)) <= maxEdge {
            return (mime, data.base64EncodedString())
        }
        guard let jpeg = downscaledJPEG(data) else {
            NSLog("grouse.attach: cannot decode %@ as an image", url.lastPathComponent)
            return nil
        }
        NSLog("grouse.attach: %@ re-encoded %d -> %d bytes", url.lastPathComponent, data.count, jpeg.count)
        return ("image/jpeg", jpeg.base64EncodedString())
    }

    /// Long edge at most `maxEdge` pixels, JPEG at falling quality until under `maxBytes`.
    static func downscaledJPEG(_ data: Data) -> Data? {
        guard let source = NSBitmapImageRep(data: data), let cg = source.cgImage else { return nil }
        let w = CGFloat(cg.width), h = CGFloat(cg.height)
        let scale = min(1, maxEdge / max(w, h))
        let size = NSSize(width: (w * scale).rounded(), height: (h * scale).rounded())
        guard let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: Int(size.width),
                                         pixelsHigh: Int(size.height), bitsPerSample: 8,
                                         samplesPerPixel: 4, hasAlpha: true, isPlanar: false,
                                         colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)
        else { return nil }
        NSGraphicsContext.saveGraphicsState()
        NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)
        NSColor.white.setFill()            // JPEG has no alpha: flatten onto white
        NSRect(origin: .zero, size: size).fill()
        NSGraphicsContext.current?.cgContext.draw(cg, in: CGRect(origin: .zero, size: size))
        NSGraphicsContext.restoreGraphicsState()
        for quality in [0.85, 0.7, 0.55, 0.4] {
            if let jpeg = rep.representation(using: .jpeg, properties: [.compressionFactor: quality]),
               jpeg.count <= maxBytes {
                return jpeg
            }
        }
        return nil
    }

    /// What a paste adds to the composer: copied files as their URLs, or a copied image
    /// (a screenshot, an image from a page) written to a PNG in the caches folder. Empty
    /// when the pasteboard holds neither, so ordinary text paste is untouched.
    static func fromPasteboard(_ pb: NSPasteboard) -> [URL] {
        if let urls = pb.readObjects(forClasses: [NSURL.self],
                                     options: [.urlReadingFileURLsOnly: true]) as? [URL],
           !urls.isEmpty {
            return urls
        }
        guard let image = NSImage(pasteboard: pb),
              let tiff = image.tiffRepresentation,
              let rep = NSBitmapImageRep(data: tiff),
              let png = rep.representation(using: .png, properties: [:]) else { return [] }
        let dir = FileManager.default.urls(for: .cachesDirectory, in: .userDomainMask)[0]
            .appendingPathComponent("grouse-pasted", isDirectory: true)
        try? FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
        let stamp = ISO8601DateFormatter().string(from: Date()).replacingOccurrences(of: ":", with: "")
        let url = dir.appendingPathComponent("Pasted image \(stamp).png")
        do {
            try png.write(to: url)
        } catch {
            NSLog("grouse.attach: cannot save the pasted image: %@", error.localizedDescription)
            return []
        }
        return [url]
    }

    /// True when a paste is ours to take: there are files or an image, and no plain text
    /// (an image copied with a caption is pasted as the caption, as everywhere else).
    static func pasteIsAttachment(_ pb: NSPasteboard) -> Bool {
        let types = pb.types ?? []
        if types.contains(.fileURL) { return true }      // Finder also puts the name as text
        if pb.string(forType: .string) != nil { return false }
        return NSImage.canInit(with: pb)
    }
}
