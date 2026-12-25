package com.extractpdf4j.ocr;

import java.awt.geom.AffineTransform;
import java.util.List;
import static com.extractpdf4j.ocr.OcrImageOptions.Point;

/** Inverse image mapping; package-private so callers configure validated document corners. */
final class ProjectiveTransform {
    private final double[] m;
    ProjectiveTransform(double... m){this.m=m.clone();}
    static ProjectiveTransform identity(){return new ProjectiveTransform(1,0,0,0,1,0,0,0,1);}
    static ProjectiveTransform affine(AffineTransform a){double[] v=new double[6];a.getMatrix(v);return new ProjectiveTransform(v[0],v[2],v[4],v[1],v[3],v[5],0,0,1);}
    Point map(double x,double y){double d=m[6]*x+m[7]*y+m[8];if(Math.abs(d)<1e-10)throw new IllegalArgumentException("Singular image mapping");return new Point((m[0]*x+m[1]*y+m[2])/d,(m[3]*x+m[4]*y+m[5])/d);}
    ProjectiveTransform multiply(ProjectiveTransform b){double[] out=new double[9];for(int r=0;r<3;r++)for(int c=0;c<3;c++)for(int k=0;k<3;k++)out[r*3+c]+=m[r*3+k]*b.m[k*3+c];return new ProjectiveTransform(out);}
    AffineTransform affine(){if(Math.abs(m[6])+Math.abs(m[7])>1e-10)throw new IllegalStateException("Perspective mapping is not affine; use sourcePolygon/sourceBox");return new AffineTransform(m[0]/m[8],m[3]/m[8],m[1]/m[8],m[4]/m[8],m[2]/m[8],m[5]/m[8]);}
    static ProjectiveTransform between(List<Point> from,List<Point> to) {
        double[][] a=new double[8][9];
        for(int i=0;i<4;i++){double x=from.get(i).x(),y=from.get(i).y(),u=to.get(i).x(),v=to.get(i).y();a[i*2]=new double[]{x,y,1,0,0,0,-u*x,-u*y,u};a[i*2+1]=new double[]{0,0,0,x,y,1,-v*x,-v*y,v};}
        for(int c=0;c<8;c++){int pivot=c;for(int r=c+1;r<8;r++)if(Math.abs(a[r][c])>Math.abs(a[pivot][c]))pivot=r;
            if(Math.abs(a[pivot][c])<1e-10)throw new IllegalArgumentException("Degenerate document quadrilateral");
            double[] row=a[c];a[c]=a[pivot];a[pivot]=row;double scale=a[c][c];for(int j=c;j<9;j++)a[c][j]/=scale;
            for(int r=0;r<8;r++)if(r!=c){double f=a[r][c];for(int j=c;j<9;j++)a[r][j]-=f*a[c][j];}}
        double[] m=new double[9];for(int i=0;i<8;i++)m[i]=a[i][8];m[8]=1;return new ProjectiveTransform(m);
    }
}
