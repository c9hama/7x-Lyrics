import UIKit

/// The picture the system shows where a song's cover goes (the Lock Screen and CarPlay's Now Playing
/// screen): a small lyrics page with the line before, the sung line large, and the two after it,
/// in the cover's colour with the cover faintly behind the words.
enum NowPlayingPicture {
    static func draw(previous: String, current: String, next: String, after: String, cover: UIImage?, tint: UIColor, number: Int? = nil) -> UIImage {
        let size = CGSize(width: 600, height: 600)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        return UIGraphicsImageRenderer(size: size, format: format).image { context in
            (cover == nil ? Brand.inkUI : tint).setFill()
            context.fill(CGRect(origin: .zero, size: size))
            if let cover, cover.size.width > 0, cover.size.height > 0 {
                let scale = max(size.width / cover.size.width, size.height / cover.size.height)
                let w = cover.size.width * scale, h = cover.size.height * scale
                cover.draw(in: CGRect(x: (size.width - w) / 2, y: (size.height - h) / 2, width: w, height: h), blendMode: .normal, alpha: 0.22)
                UIColor.black.withAlphaComponent(0.28).setFill()
                context.fill(CGRect(origin: .zero, size: size), blendMode: .normal)
            }
            let style = NSMutableParagraphStyle()
            style.alignment = .center
            style.lineBreakMode = .byWordWrapping
            func text(_ words: String, _ rect: CGRect, _ points: CGFloat, _ weight: UIFont.Weight, _ alpha: CGFloat) {
                (words as NSString).draw(with: rect, options: [.usesLineFragmentOrigin, .truncatesLastVisibleLine], attributes: [
                    .font: UIFont.systemFont(ofSize: points, weight: weight),
                    .foregroundColor: UIColor.white.withAlphaComponent(alpha), .paragraphStyle: style], context: nil)
            }
            text(previous, CGRect(x: 30, y: 40, width: 540, height: 90), 30, .medium, 0.35)
            text(current, CGRect(x: 30, y: 160, width: 540, height: 230), current.count > 40 ? 46 : 58, .bold, 1)
            text(next, CGRect(x: 30, y: 410, width: 540, height: 90), 32, .medium, 0.55)
            text(after, CGRect(x: 30, y: 505, width: 540, height: 70), 28, .medium, 0.28)
            if let number {
                ("#\(number)" as NSString).draw(at: CGPoint(x: 500, y: 560), withAttributes: [
                    .font: UIFont.monospacedDigitSystemFont(ofSize: 26, weight: .semibold), .foregroundColor: UIColor.white.withAlphaComponent(0.8)])
            }
        }
    }
}

extension UIImage {
    /// The picture's average colour, darkened so white words read on it.
    var backdropColor: UIColor {
        let size = CGSize(width: 1, height: 1)
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let pixel = UIGraphicsImageRenderer(size: size, format: format).image { _ in draw(in: CGRect(origin: .zero, size: size)) }
        guard let cg = pixel.cgImage, let data = cg.dataProvider?.data, let bytes = CFDataGetBytePtr(data) else { return Brand.inkUI }
        let little = cg.bitmapInfo.contains(.byteOrder32Little)
        let r = CGFloat(bytes[little ? 2 : 0]) / 255, g = CGFloat(bytes[1]) / 255, b = CGFloat(bytes[little ? 0 : 2]) / 255
        var h: CGFloat = 0, s: CGFloat = 0, v: CGFloat = 0, a: CGFloat = 0
        UIColor(red: r, green: g, blue: b, alpha: 1).getHue(&h, saturation: &s, brightness: &v, alpha: &a)
        return UIColor(hue: h, saturation: min(s * 1.15, 0.75), brightness: min(max(v * 0.55, 0.16), 0.34), alpha: 1)
    }

    /// A small square copy, for the song tile.
    func squareJPEG(side: CGFloat = 240) -> Data? {
        guard size.width > 0, size.height > 0 else { return nil }
        let format = UIGraphicsImageRendererFormat()
        format.scale = 1
        format.opaque = true
        let small = UIGraphicsImageRenderer(size: CGSize(width: side, height: side), format: format).image { _ in
            let scale = max(side / size.width, side / size.height)
            let w = size.width * scale, h = size.height * scale
            draw(in: CGRect(x: (side - w) / 2, y: (side - h) / 2, width: w, height: h))
        }
        return small.jpegData(compressionQuality: 0.7)
    }
}
