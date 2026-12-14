// Render the Grouse icon (the desktop's SVG, the one source of the artwork) into a macOS
// .icns: every size an iconset needs, the artwork inset to the 824/1024 body Apple's icon
// grid uses so it sits in the Dock like other apps. Run by build.sh:
//   swift make-icon.swift <icon.svg> <out.icns>
import AppKit

let args = CommandLine.arguments
guard args.count == 3 else {
    FileHandle.standardError.write("usage: make-icon.swift <icon.svg> <out.icns>\n".data(using: .utf8)!)
    exit(2)
}
let svgURL = URL(fileURLWithPath: args[1])
let outURL = URL(fileURLWithPath: args[2])
guard let art = NSImage(contentsOf: svgURL) else {
    FileHandle.standardError.write("make-icon: cannot read \(svgURL.path)\n".data(using: .utf8)!)
    exit(1)
}

let iconset = FileManager.default.temporaryDirectory
    .appendingPathComponent("Grouse-\(UUID().uuidString).iconset")
try FileManager.default.createDirectory(at: iconset, withIntermediateDirectories: true)

func render(_ pixels: Int) -> Data {
    let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: pixels, pixelsHigh: pixels,
                               bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true, isPlanar: false,
                               colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!
    rep.size = NSSize(width: pixels, height: pixels)
    NSGraphicsContext.saveGraphicsState()
    NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: rep)
    NSGraphicsContext.current?.imageInterpolation = .high
    let body = CGFloat(pixels) * 824 / 1024
    let inset = (CGFloat(pixels) - body) / 2
    art.draw(in: NSRect(x: inset, y: inset, width: body, height: body))
    NSGraphicsContext.restoreGraphicsState()
    return rep.representation(using: .png, properties: [:])!
}

for points in [16, 32, 128, 256, 512] {
    try render(points).write(to: iconset.appendingPathComponent("icon_\(points)x\(points).png"))
    try render(points * 2).write(to: iconset.appendingPathComponent("icon_\(points)x\(points)@2x.png"))
}

let iconutil = Process()
iconutil.executableURL = URL(fileURLWithPath: "/usr/bin/iconutil")
iconutil.arguments = ["-c", "icns", iconset.path, "-o", outURL.path]
try iconutil.run()
iconutil.waitUntilExit()
try? FileManager.default.removeItem(at: iconset)
guard iconutil.terminationStatus == 0 else {
    FileHandle.standardError.write("make-icon: iconutil failed\n".data(using: .utf8)!)
    exit(1)
}
print("make-icon: wrote \(outURL.path)")
