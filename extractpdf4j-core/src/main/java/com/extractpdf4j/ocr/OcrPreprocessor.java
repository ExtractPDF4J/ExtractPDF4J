package com.extractpdf4j.ocr;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;

/** Conservative, optional preprocessing with an invertible source-coordinate mapping. */
public final class OcrPreprocessor {
    private OcrPreprocessor() {}
    public record Prepared(BufferedImage image, AffineTransform toOriginal, double dpi, double angle) {
        public Prepared { toOriginal = new AffineTransform(toOriginal); }
        @Override public AffineTransform toOriginal() { return new AffineTransform(toOriginal); }
        public OcrEngine.Box sourceBox(OcrEngine.Box box) {
            double minX = Double.POSITIVE_INFINITY, minY = minX, maxX = -minX, maxY = -minX;
            for (double x : new double[]{box.x(), box.x() + box.width()}) {
                for (double y : new double[]{box.y(), box.y() + box.height()}) {
                    Point2D p = toOriginal.transform(new Point2D.Double(x, y), null);
                    minX = Math.min(minX, p.getX()); maxX = Math.max(maxX, p.getX());
                    minY = Math.min(minY, p.getY()); maxY = Math.max(maxY, p.getY());
                }
            }
            double scale = 72.0 / dpi;
            return new OcrEngine.Box(minX * scale, minY * scale, (maxX - minX) * scale, (maxY - minY) * scale);
        }
    }
    public static Prepared prepare(BufferedImage image, double dpi, OcrOptions options) {
        if (image == null || options == null || !Double.isFinite(dpi) || dpi<=0)
            throw new IllegalArgumentException("Image, options and positive finite DPI are required");
        if ((long)image.getWidth() * image.getHeight() > options.maxPixels())
            throw new IllegalArgumentException("Rendered page exceeds OCR pixel budget");
        double angle = options.deskew() ? estimateSkew(image) : 0;
        BufferedImage output = image;
        AffineTransform transform = new AffineTransform();
        if (angle != 0) {
            transform.rotate(Math.toRadians(angle), image.getWidth()/2.0, image.getHeight()/2.0);
            output = new BufferedImage(image.getWidth(), image.getHeight(), BufferedImage.TYPE_INT_RGB);
            Graphics2D g = output.createGraphics();
            g.setColor(Color.WHITE); g.fillRect(0, 0, output.getWidth(), output.getHeight());
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            g.drawImage(image, transform, null); g.dispose();
        }
        if (options.binarize()) {
            BufferedImage binary = new BufferedImage(output.getWidth(), output.getHeight(), BufferedImage.TYPE_BYTE_BINARY);
            Graphics2D g = binary.createGraphics(); g.drawImage(output, 0, 0, null); g.dispose(); output = binary;
        }
        try { return new Prepared(output, transform.createInverse(), dpi, angle); }
        catch (NoninvertibleTransformException e) { throw new IllegalArgumentException("Invalid OCR transform", e); }
    }
    /** Small-angle deskew only. Large orientation changes require an engine/layout provider. */
    static double estimateSkew(BufferedImage source) {
        double scale = Math.min(1.0, 700.0 / source.getWidth());
        int width = Math.max(1, (int)(source.getWidth()*scale));
        int height = Math.max(1, (int)(source.getHeight()*scale));
        BufferedImage small = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = small.createGraphics(); g.drawImage(source, 0, 0, width, height, null); g.dispose();
        double baseline = projectionScore(small, 0), best = baseline, angle = 0;
        for (double a = -3; a <= 3; a += 0.5) {
            double score = projectionScore(small, a);
            if (score > best) { best = score; angle = a; }
        }
        return best > baseline * 1.08 ? angle : 0;
    }
    private static double projectionScore(BufferedImage image, double degrees) {
        double radians = Math.toRadians(degrees), sin = Math.sin(radians), cos = Math.cos(radians);
        int[] rows = new int[image.getHeight() + image.getWidth() + 4];
        int offset = image.getWidth()/2 + 2;
        for (int y = 0; y < image.getHeight(); y += 2) for (int x = 0; x < image.getWidth(); x += 2) {
            if ((image.getRGB(x,y) & 255) > 160) continue;
            int target = (int)Math.round((x-image.getWidth()/2.0)*sin + (y-image.getHeight()/2.0)*cos + image.getHeight()/2.0) + offset;
            if (target >= 0 && target < rows.length) rows[target]++;
        }
        double score = 0;
        for (int count : rows) score += (double)count * count;
        return score;
    }
}
