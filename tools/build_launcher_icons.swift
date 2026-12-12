// Run from the repository root: swift tools/build_launcher_icons.swift
// Only resizes and packages the generated artwork; does not redraw the mascot.
import AppKit

let root = URL(fileURLWithPath: FileManager.default.currentDirectoryPath)
let source = NSBitmapImageRep(data: try Data(contentsOf: root.appendingPathComponent("artifacts/branding/lamb-logo-source.png")))!
var left = source.pixelsWide, top = source.pixelsHigh, right = 0, bottom = 0
for y in 0..<source.pixelsHigh {
    for x in 0..<source.pixelsWide {
        if source.colorAt(x: x, y: y)!.alphaComponent > 0.03 {
            left = min(left, x); right = max(right, x)
            top = min(top, y); bottom = max(bottom, y)
        }
    }
}
let crop = source.cgImage!.cropping(to: CGRect(x: left, y: top, width: right-left+1, height: bottom-top+1))!
let mascot = NSImage(cgImage: crop, size: NSSize(width: crop.width, height: crop.height))
let red = NSColor(srgbRed: 173/255, green: 53/255, blue: 44/255, alpha: 1)
func render(_ path: String, size: Int, fraction: Double, background: Bool, circle: Bool = false) throws {
    let bitmap = NSBitmapImageRep(bitmapDataPlanes: nil, pixelsWide: size, pixelsHigh: size, bitsPerSample: 8, samplesPerPixel: 4, hasAlpha: true, isPlanar: false, colorSpaceName: .deviceRGB, bytesPerRow: 0, bitsPerPixel: 0)!
    NSGraphicsContext.saveGraphicsState()
    NSGraphicsContext.current = NSGraphicsContext(bitmapImageRep: bitmap)
    let canvas = NSRect(x: 0, y: 0, width: size, height: size)
    if circle { NSBezierPath(ovalIn: canvas).addClip() }
    if background { red.setFill(); canvas.fill() }
    let scale = Double(size) * fraction / Double(max(crop.width, crop.height))
    let w = Double(crop.width)*scale, h = Double(crop.height)*scale
    NSGraphicsContext.current!.imageInterpolation = .high
    mascot.draw(in: NSRect(x: (Double(size)-w)/2, y: (Double(size)-h)/2, width: w, height: h))
    NSGraphicsContext.restoreGraphicsState()
    let url = root.appendingPathComponent(path)
    try FileManager.default.createDirectory(at: url.deletingLastPathComponent(), withIntermediateDirectories: true)
    try bitmap.representation(using: .png, properties: [:])!.write(to: url)
}
try render("app/src/main/res/drawable-nodpi/launcher_foreground.png", size: 432, fraction: 0.60, background: false)
try render("artifacts/branding/lamb-logo.png", size: 1024, fraction: 0.86, background: true)
try render("artifacts/branding/lamb-logo-round.png", size: 512, fraction: 0.86, background: true, circle: true)
for (density, size) in [("mdpi",48),("hdpi",72),("xhdpi",96),("xxhdpi",144),("xxxhdpi",192)] {
    try render("app/src/main/res/mipmap-\(density)/ic_launcher.png", size: size, fraction: 0.86, background: true)
}
print("Packaged launcher icons; source alpha bounds: \(left),\(top)–\(right),\(bottom)")
