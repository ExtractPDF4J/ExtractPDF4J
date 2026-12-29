import com.extractpdf4j.parsers.IntelligentOcrParser;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.io.File;

/** Generate variants in memory. Does not require or supply a known correction angle to OCR. */
public class ReceiptStress {
    public static void main(String[] args)throws Exception {
        BufferedImage input=ImageIO.read(new File(args[0]));
        for(int turns:new int[]{0,1,2,3}) {
            double scale=turns==0?.5:1;
            int w=(int)(scale*input.getWidth()),h=(int)(scale*input.getHeight());
            var output=new BufferedImage(turns%2==0?w:h,turns%2==0?h:w,BufferedImage.TYPE_INT_RGB);
            var graphics=output.createGraphics();
            graphics.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
            graphics.translate(output.getWidth()/2.0,output.getHeight()/2.0);
            graphics.rotate(turns*Math.PI/2);
            graphics.drawImage(input,-w/2,-h/2,w,h,null);
            graphics.dispose();
            var page=new IntelligentOcrParser().adaptivePreparation(true,true)
                    .parseDocument(output,150*scale).pages().get(0);
            System.out.println(turns*90+" deg "+scale+"x "+page.classification().type()+
                    " rows="+page.records().size()+" fields="+page.fields().size()+" "+page.preparation());
            output.flush();
        }
    }
}
