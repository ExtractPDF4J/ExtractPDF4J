import com.extractpdf4j.ocr.*;
import javax.imageio.ImageIO;
import java.io.File;
import java.util.Arrays;
public class PreprocessTiming {
    public static void main(String[] args)throws Exception {
        var image=ImageIO.read(new File(args[0]));
        var options=OcrAdaptivePreparation.propose(image,OcrImageOptions.none(),true,false).options();
        long[] times=new long[15];
        long checksum=0;
        for(int n=-5;n<times.length;n++){
            long start=System.nanoTime();
            var p=OcrPreprocessor.prepare(image,150,OcrOptions.quality(),options);
            if(n>=0)times[n]=System.nanoTime()-start;
            for(int y=0;y<p.image().getHeight();y+=19)for(int x=0;x<p.image().getWidth();x+=19)
                checksum+=p.image().getRGB(x,y);
        }
        Arrays.sort(times);
        System.out.println(args[0]+" median_ms="+times[7]/1e6+" checksum="+checksum);
    }
}
