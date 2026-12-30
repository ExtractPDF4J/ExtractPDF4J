package com.extractpdf4j.ocr;

import java.awt.*;
import java.awt.geom.*;
import java.awt.image.BufferedImage;

/** Conservative, optional preprocessing with an invertible source-coordinate mapping. */
public final class OcrPreprocessor {
    private OcrPreprocessor() {}
    public static final class Prepared {
        private final BufferedImage image;
        private final ProjectiveTransform mapping;
        private final double dpi,angle;
        private final OcrDewarp.Warp warp;
        public Prepared(BufferedImage image,AffineTransform toOriginal,double dpi,double angle) {
            this(image,ProjectiveTransform.affine(toOriginal),dpi,angle,null);
        }
        private Prepared(BufferedImage image,ProjectiveTransform mapping,double dpi,double angle,OcrDewarp.Warp warp) {
            this.image=image;this.mapping=mapping;this.dpi=dpi;this.angle=angle;this.warp=warp;
        }
        public BufferedImage image(){return image;}
        public double dpi(){return dpi;}
        public double angle(){return angle;}
        public boolean dewarped(){return warp!=null;}
        public AffineTransform toOriginal(){if(warp!=null)throw new IllegalStateException("Dewarp mapping is nonlinear; use source geometry");return mapping.affine();}
        public java.util.List<OcrImageOptions.Point> sourcePolygon(OcrEngine.Box box) {
            return java.util.List.of(point(box.x(),box.y()),point(box.x()+box.width(),box.y()),
                    point(box.x()+box.width(),box.y()+box.height()),point(box.x(),box.y()+box.height()));
        }
        private OcrImageOptions.Point point(double x,double y) {var warped=warp==null?new OcrImageOptions.Point(x,y):warp.source(x,y);var p=mapping.map(warped.x(),warped.y());return new OcrImageOptions.Point(p.x()*72/dpi,p.y()*72/dpi);}
        public OcrEngine.Box sourceBox(OcrEngine.Box box) {
            var points=new java.util.ArrayList<>(sourcePolygon(box));
            if(warp!=null)for(int i=1;i<8;i++){double px=box.x()+box.width()*i/8;points.add(point(px,box.y()));points.add(point(px,box.y()+box.height()));}
            double x=points.stream().mapToDouble(OcrImageOptions.Point::x).min().orElse(0),y=points.stream().mapToDouble(OcrImageOptions.Point::y).min().orElse(0);
            return new OcrEngine.Box(x,y,points.stream().mapToDouble(OcrImageOptions.Point::x).max().orElse(x)-x,points.stream().mapToDouble(OcrImageOptions.Point::y).max().orElse(y)-y);
        }
    }
    /** Rotate the prepared analysis view without modifying source observations.
     * Nonlinear dewarp is intentionally excluded; its inverse cannot be
     * composed with this affine-only path. */
    static Prepared rotatePrepared(Prepared prepared,int turns){
        if(turns<1||turns>3||prepared.dewarped())throw new IllegalArgumentException("Unsupported analysis rotation");
        BufferedImage original=prepared.image();
        int w=original.getWidth(),h=original.getHeight();
        AffineTransform forward=switch(turns){
            case 1 -> new AffineTransform(0,1,-1,0,h,0);
            case 2 -> new AffineTransform(-1,0,0,-1,w,h);
            default -> new AffineTransform(0,-1,1,0,0,w);
        };
        BufferedImage rotated=draw(original,forward,turns%2==0?w:h,turns%2==0?h:w);
        try {
            return new Prepared(rotated,prepared.mapping.multiply(ProjectiveTransform.affine(forward.createInverse())),
                    prepared.dpi,prepared.angle,null);
        }catch(NoninvertibleTransformException impossible){rotated.flush();throw new IllegalStateException(impossible);}
    }
    public static Prepared prepare(BufferedImage image,double dpi,OcrOptions options) {return prepare(image,dpi,options,OcrImageOptions.none());}
    public static Prepared prepare(BufferedImage image,double dpi,OcrOptions options,OcrImageOptions extra) {
        if(image==null||options==null||extra==null||!Double.isFinite(dpi)||dpi<=0)throw new IllegalArgumentException("Image, options and positive finite DPI required");
        budget(image.getWidth(),image.getHeight(),options.maxPixels());
        BufferedImage output=image;ProjectiveTransform mapping=ProjectiveTransform.identity();
        if(!extra.documentCorners().isEmpty()) {
            var corners=extra.documentCorners();double sign=0;
            for(int i=0;i<4;i++) {
                var a=corners.get(i);var b=corners.get((i+1)%4);var c=corners.get((i+2)%4);
                if(a.x()<0||a.y()<0||a.x()>image.getWidth()||a.y()>image.getHeight())throw new IllegalArgumentException("Document corner outside image");
                double cross=(b.x()-a.x())*(c.y()-b.y())-(b.y()-a.y())*(c.x()-b.x());
                if(cross<=0||i>0&&Math.signum(cross)!=sign)throw new IllegalArgumentException("Corners must form a convex clockwise TL,TR,BR,BL quadrilateral");sign=Math.signum(cross);
            }
            int width=Math.max(1,(int)Math.round(Math.max(distance(corners.get(0),corners.get(1)),distance(corners.get(3),corners.get(2)))));
            int height=Math.max(1,(int)Math.round(Math.max(distance(corners.get(0),corners.get(3)),distance(corners.get(1),corners.get(2)))));
            budget(width,height,options.maxPixels());
            mapping=ProjectiveTransform.between(java.util.List.of(new OcrImageOptions.Point(0,0),new OcrImageOptions.Point(width,0),new OcrImageOptions.Point(width,height),new OcrImageOptions.Point(0,height)),corners);
            output=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);
            for(int y=0;y<height;y++)for(int x=0;x<width;x++){var p=mapping.map(x+.5,y+.5);output.setRGB(x,y,sample(image,p.x()-.5,p.y()-.5));}
        }
        int turns=extra.quarterTurnsClockwise();
        if(turns!=0) {
            int width=(turns%2==0)?output.getWidth():output.getHeight(),height=(turns%2==0)?output.getHeight():output.getWidth();
            AffineTransform rotation=new AffineTransform();
            if(turns==1){rotation.translate(output.getHeight(),0);rotation.rotate(Math.PI/2);}
            if(turns==2){rotation.translate(output.getWidth(),output.getHeight());rotation.rotate(Math.PI);}
            if(turns==3){rotation.translate(0,output.getWidth());rotation.rotate(-Math.PI/2);}
            output=draw(output,rotation,width,height);
            try{mapping=mapping.multiply(ProjectiveTransform.affine(rotation.createInverse()));}catch(NoninvertibleTransformException e){throw new IllegalArgumentException(e);}
        }
        if(extra.normalizeIllumination())output=normalize(output);
        double angle=options.deskew()?estimateSkew(output):0;
        if(angle!=0) {
            var rotate=AffineTransform.getRotateInstance(Math.toRadians(angle),output.getWidth()/2.0,output.getHeight()/2.0);
            output=draw(output,rotate,output.getWidth(),output.getHeight());
            try{mapping=mapping.multiply(ProjectiveTransform.affine(rotate.createInverse()));}catch(NoninvertibleTransformException e){throw new IllegalArgumentException(e);}
        }
        if(options.binarize()) {BufferedImage binary=new BufferedImage(output.getWidth(),output.getHeight(),BufferedImage.TYPE_BYTE_BINARY);Graphics2D g=binary.createGraphics();g.drawImage(output,0,0,null);g.dispose();output=binary;}
        OcrDewarp.Warp warp=null;
        if(extra.dewarp()) {warp=OcrDewarp.detect(output).orElse(null);if(warp!=null)output=warp.rectify(output);}
        return new Prepared(output,mapping,dpi,angle,warp);
    }
    private static void budget(int width,int height,long limit){if(width<1||height<1||(long)width*height>limit)throw new IllegalArgumentException("Rendered page exceeds OCR pixel budget");}
    private static double distance(OcrImageOptions.Point a,OcrImageOptions.Point b){return Math.hypot(a.x()-b.x(),a.y()-b.y());}
    private static BufferedImage draw(BufferedImage image,AffineTransform transform,int width,int height) {
        BufferedImage output=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);Graphics2D g=output.createGraphics();g.setColor(Color.WHITE);g.fillRect(0,0,width,height);
        g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);g.drawImage(image,transform,null);g.dispose();return output;
    }
    private static int sample(BufferedImage image,double x,double y) {
        if(x<0||y<0||x>image.getWidth()-1||y>image.getHeight()-1)return 0xffffff;
        int x0=(int)x,y0=(int)y,x1=Math.min(x0+1,image.getWidth()-1),y1=Math.min(y0+1,image.getHeight()-1);double dx=x-x0,dy=y-y0;int result=0;
        int tl=image.getRGB(x0,y0),tr=image.getRGB(x1,y0),bl=image.getRGB(x0,y1),br=image.getRGB(x1,y1);
        for(int shift=16;shift>=0;shift-=8){double a=(tl>>shift)&255,b=(tr>>shift)&255,c=(bl>>shift)&255,d=(br>>shift)&255;int v=(int)Math.round(a*(1-dx)*(1-dy)+b*dx*(1-dy)+c*(1-dx)*dy+d*dx*dy);result|=v<<shift;}return result;
    }
    /** Estimate slowly varying background on a bounded grid; preserve source and avoid hard thresholding. */
    private static BufferedImage normalize(BufferedImage image) {
        double scale=Math.min(1,512.0/Math.max(image.getWidth(),image.getHeight()));int w=Math.max(1,(int)(image.getWidth()*scale)),h=Math.max(1,(int)(image.getHeight()*scale));
        // Estimate background in the same encoded luminance space as the source.
        // Drawing RGB into a gray raster first can apply an extra gamma transform.
        long[][] integral=new long[h+1][w+1];
        for(int y=1;y<=h;y++)for(int x=1;x<=w;x++) {
            int rgb=image.getRGB((int)((x-.5)*image.getWidth()/w),(int)((y-.5)*image.getHeight()/h));
            int gray=(((rgb>>16)&255)*30+((rgb>>8)&255)*59+(rgb&255)*11)/100;
            integral[y][x]=gray+integral[y-1][x]+integral[y][x-1]-integral[y-1][x-1];
        }
        int[][] background=new int[h][w];int radius=Math.max(8,Math.min(w,h)/12);
        for(int y=0;y<h;y++)for(int x=0;x<w;x++){int x0=Math.max(0,x-radius),y0=Math.max(0,y-radius),x1=Math.min(w,x+radius+1),y1=Math.min(h,y+radius+1);int v=(int)((integral[y1][x1]-integral[y0][x1]-integral[y1][x0]+integral[y0][x0])/((x1-x0)*(y1-y0)));background[y][x]=v;}
        BufferedImage output=new BufferedImage(image.getWidth(),image.getHeight(),BufferedImage.TYPE_BYTE_GRAY);
        // Interpolate the sampled background rather than introducing tile edges.
        // Bulk row conversion avoids a color-model conversion for each background lookup.
        int[] row=new int[image.getWidth()];
        int[] columns=new int[row.length];
        double[] weights=new double[row.length];
        for(int x=0;x<row.length;x++) {
            double fx=Math.max(0,(x+.5)*w/image.getWidth()-.5);
            columns[x]=Math.min(w-1,(int)fx);
            weights[x]=fx-columns[x];
        }
        // Convert encoded gray to the raster color space once per level.
        byte[] levels=new byte[256],pixels=new byte[row.length];
        for(int i=0;i<levels.length;i++) {
            output.setRGB(0,0,0xff000000|i*0x010101);
            levels[i]=(byte)output.getRaster().getSample(0,0,0);
        }
        for(int y=0;y<image.getHeight();y++) {
            image.getRGB(0,y,row.length,1,row,0,row.length);
            double fy=Math.max(0,(y+.5)*h/image.getHeight()-.5);
            int top=Math.min(h-1,(int)fy),bottom=Math.min(h-1,top+1);
            for(int x=0;x<row.length;x++) {
                int left=columns[x],right=Math.min(w-1,left+1);
                double a=background[top][left]+weights[x]*(background[top][right]-background[top][left]);
                double b=background[bottom][left]+weights[x]*(background[bottom][right]-background[bottom][left]);
                int bg=(int)Math.round(a+(fy-top)*(b-a));
                int rgb=row[x],gray=(((rgb>>16)&255)*30+((rgb>>8)&255)*59+(rgb&255)*11)/100;
                pixels[x]=levels[Math.min(255,gray*255/Math.max(32,bg))];
            }
            output.getRaster().setDataElements(0,y,row.length,1,pixels);
        }
        return output;
    }
    /** Small-angle deskew only. Large orientation changes require an engine/layout provider. */
    static double estimateSkew(BufferedImage source) {
        double scale = Math.min(1.0, 700.0 / Math.max(source.getWidth(),source.getHeight()));
        int width = Math.max(1, (int)(source.getWidth()*scale));
        int height = Math.max(1, (int)(source.getHeight()*scale));
        BufferedImage small = new BufferedImage(width, height, BufferedImage.TYPE_BYTE_GRAY);
        Graphics2D g = small.createGraphics(); g.drawImage(source, 0, 0, width, height, null); g.dispose();
        // Reuse foreground positions for all trial angles.
        int[] ink=new int[((width+1)/2)*((height+1)/2)];
        int count=0;
        for(int y=0;y<height;y+=2)for(int x=0;x<width;x+=2)
            if((small.getRGB(x,y)&255)<=160)ink[count++]=y*width+x;
        if(count==0)return 0;
        int[] rows=new int[width+height+4];
        double baseline = projectionScore(small, ink, count, rows, 0), best = baseline, angle = 0;
        for (double a = -3; a <= 3; a += 0.5) {
            double score = projectionScore(small, ink, count, rows, a);
            if (score > best) { best = score; angle = a; }
        }
        return best > baseline * 1.08 ? angle : 0;
    }
    private static double projectionScore(BufferedImage image, int[] ink, int size, int[] rows, double degrees) {
        double radians = Math.toRadians(degrees), sin = Math.sin(radians), cos = Math.cos(radians);
        java.util.Arrays.fill(rows,0);
        int offset = image.getWidth()/2 + 2;
        for(int i=0;i<size;i++) {
            int x=ink[i]%image.getWidth(),y=ink[i]/image.getWidth();
            int target = (int)Math.round((x-image.getWidth()/2.0)*sin + (y-image.getHeight()/2.0)*cos + image.getHeight()/2.0) + offset;
            if (target >= 0 && target < rows.length) rows[target]++;
        }
        double score = 0;
        for (int count : rows) score += (double)count * count;
        return score;
    }
}
