import AppKit
import Foundation
import Testing
@testable import Grouse

// Images go inline so the model sees them; other files are uploaded; a large image is
// shrunk under the API's limits rather than refused.

private func writePNG(width: Int, height: Int, to url: URL) throws {
    let rep = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: width, pixelsHigh: height,
                               bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true, isPlanar: false,
                               colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!
    try rep.representation(using: .png, properties: [:])!.write(to: url)
}

private func tempDir() throws -> URL {
    let dir = FileManager.default.temporaryDirectory.appendingPathComponent(UUID().uuidString)
    try FileManager.default.createDirectory(at: dir, withIntermediateDirectories: true)
    return dir
}

@Test func imagesGoInlineAndOtherFilesAreUploaded() throws {
    let dir = try tempDir()
    let png = dir.appendingPathComponent("shot.png")
    let pdf = dir.appendingPathComponent("report.pdf")
    try writePNG(width: 40, height: 30, to: png)
    try Data("%PDF-1.4".utf8).write(to: pdf)
    let (images, paths) = Attachments.split([png, pdf])
    #expect(images.count == 1)
    #expect(images.first?.mime == "image/png")
    #expect(paths == [pdf.path])
}

@Test func aHugeImageIsShrunkToAJPEGWithinTheLimits() throws {
    let dir = try tempDir()
    let png = dir.appendingPathComponent("big.png")
    try writePNG(width: 4000, height: 1000, to: png)
    let block = try #require(Attachments.imageBlock(png))
    #expect(block.mime == "image/jpeg")
    let data = try #require(Data(base64Encoded: block.base64))
    let rep = try #require(NSBitmapImageRep(data: data))
    #expect(rep.pixelsWide == 2000)
    #expect(rep.pixelsHigh == 500)
    #expect(data.count <= Attachments.maxBytes)
}

@Test func anUnreadableImageIsSentAsAFileInstead() throws {
    let dir = try tempDir()
    let fake = dir.appendingPathComponent("broken.png")
    try Data("not an image".utf8).write(to: fake)
    let (images, paths) = Attachments.split([fake])
    #expect(images.isEmpty)
    #expect(paths == [fake.path])
}
