import SwiftUI

/// The logo: "hu" drawn in one line, so the letters are also a sound wave. The app icon is rendered from it too.
struct HumMark: Shape {
    func path(in rect: CGRect) -> Path {
        var p = Path()
        p.move(to: CGPoint(x: 22, y: 16))
        p.addLine(to: CGPoint(x: 22, y: 78))
        p.addLine(to: CGPoint(x: 22, y: 52))
        p.addArc(center: CGPoint(x: 36, y: 52), radius: 14, startAngle: .degrees(180), endAngle: .degrees(360), clockwise: false)
        p.addLine(to: CGPoint(x: 50, y: 64))
        p.addArc(center: CGPoint(x: 64, y: 64), radius: 14, startAngle: .degrees(180), endAngle: .degrees(0), clockwise: true)
        p.addLine(to: CGPoint(x: 78, y: 44))
        let scale = min(rect.width, rect.height) / 100
        return p.applying(CGAffineTransform(translationX: rect.midX - 50 * scale, y: rect.midY - 50 * scale).scaledBy(x: scale, y: scale))
    }
}
