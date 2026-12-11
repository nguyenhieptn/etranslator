// Xuất icon App Store 1024 × 1024 (PNG không trong suốt, ô trắng vuông, hệ thống tự bo góc) từ biểu tượng vector của logo.
//   swift tools/gen_ios_icon.swift docs/brand/assets/expanda-symbol.svg ios/iosApp/Assets.xcassets/AppIcon.appiconset/icon.png
import AppKit
let a = CommandLine.arguments
guard a.count == 3, let svg = NSImage(contentsOfFile: a[1]) else { fatalError("usage: <symbol.svg> <out.png>") }
let n = 1024
let ctx = CGContext(data: nil, width: n, height: n, bitsPerComponent: 8, bytesPerRow: 0, space: CGColorSpace(name: CGColorSpace.sRGB)!,
                    bitmapInfo: CGImageAlphaInfo.noneSkipLast.rawValue)!
ctx.setFillColor(CGColor(red: 1, green: 1, blue: 1, alpha: 1))
ctx.fill(CGRect(x: 0, y: 0, width: n, height: n))
NSGraphicsContext.current = NSGraphicsContext(cgContext: ctx, flipped: false)
let side = CGFloat(n) * 0.72 // cùng tỉ lệ với ô trắng của logo ngang (BrandMark.kt)
let off = (CGFloat(n) - side) / 2
svg.draw(in: NSRect(x: off, y: off, width: side, height: side))
let rep = NSBitmapImageRep(cgImage: ctx.makeImage()!)
try! rep.representation(using: .png, properties: [:])!.write(to: URL(fileURLWithPath: a[2]))
