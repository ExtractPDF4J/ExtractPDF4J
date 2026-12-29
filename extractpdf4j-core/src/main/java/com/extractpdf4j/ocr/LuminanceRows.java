package com.extractpdf4j.ocr;

import java.awt.image.BufferedImage;

/** Request-local scanline storage. Preserve getRGB gamma for byte gray images. */
final class LuminanceRows {
    private final BufferedImage image;
    private final int[] row;
    private final int[] lookup;
    private Object pixels;

    LuminanceRows(BufferedImage image) {
        this.image=image;
        row=new int[image.getWidth()];
        if(image.getType()==BufferedImage.TYPE_BYTE_GRAY) {
            lookup=new int[256];
            for(int i=0;i<256;i++)lookup[i]=image.getColorModel().getRGB(new byte[]{(byte)i})&255;
        } else lookup=null;
    }

    int[] read(int y) {
        int type=image.getType();
        if(lookup!=null || type==BufferedImage.TYPE_3BYTE_BGR) {
            // Raster data elements use logical band order, including for BGR storage.
            pixels=image.getRaster().getDataElements(0,y,row.length,1,pixels);
            byte[] raw=(byte[])pixels;
            if(lookup!=null) {
                for(int x=0;x<row.length;x++)row[x]=lookup[raw[x]&255];
            } else {
                for(int x=0,i=0;x<row.length;x++,i+=3)
                    row[x]=((raw[i]&255)*30+(raw[i+1]&255)*59+(raw[i+2]&255)*11)/100;
            }
        } else {
            if(type==BufferedImage.TYPE_INT_RGB || type==BufferedImage.TYPE_INT_ARGB)
                image.getRaster().getDataElements(0,y,row.length,1,row);
            else image.getRGB(0,y,row.length,1,row,0,row.length);
            for(int x=0;x<row.length;x++){
                int rgb=row[x];
                row[x]=(((rgb>>16)&255)*30+((rgb>>8)&255)*59+(rgb&255)*11)/100;
            }
        }
        return row;
    }
}
