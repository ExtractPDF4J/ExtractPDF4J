import com.extractpdf4j.parsers.IntelligentOcrParser;
import java.nio.file.*;
import javax.imageio.ImageIO;
public class DevelopmentSweep {
    public static void main(String[] args) throws Exception {
        Path dir=Files.createDirectories(Path.of(args[0]));
        for(int i=1;i<args.length;i++) {
            var path=Path.of(args[i]);
            String id=path.getFileName().toString().replaceFirst("[.]png$","");
            var image=ImageIO.read(path.toFile());
            long start=System.nanoTime();
            var p=new IntelligentOcrParser().adaptivePreparation(true,false)
                    .parseDocument(image,150).pages().get(0);
            long ms=(System.nanoTime()-start)/1000000;
            Files.writeString(dir.resolve(id+".txt"),p.text());
            System.out.println(String.join("\t",id,p.classification().type().name(),
                    ""+p.records().size(),""+ms,String.join(",",p.preparation())));
            image.flush();
        }
    }
}
