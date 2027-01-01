package com.extractpdf4j.parsers;

import com.extractpdf4j.helpers.*;
import com.extractpdf4j.ocr.*;
import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.rendering.ImageType;
import org.apache.pdfbox.rendering.PDFRenderer;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.Path;
import java.util.*;
import java.util.stream.IntStream;

/**
 * Unified OCR mode: complete document output with a table-only projection for the legacy
 * BaseParser contract. Instantiate per document; no processing or model calls are made remotely
 * by the built-in Tesseract provider. External providers are controlled by their own configuration.
 */
public final class IntelligentOcrParser extends BaseParser {
    private float renderDpi=300;
    private boolean renderSubsampling=true;
    private String language=System.getProperty("tess.lang","eng");
    private int psm=Integer.getInteger("tess.psm",3);
    private int maxPages=200;
    private int maxDocumentTokens=100_000;
    private boolean visualArtifacts=true;
    // Null means the conservative default photo probe; an explicit false
    // preserves the previous opt-out behavior.
    private Boolean autoBoundary;
    private boolean autoOrientation=false,mrzRetry=false,pageRecovery=true;
    private boolean advancedSpatialLayout=false;
    private OcrEngine neuralRecovery;
    private boolean neuralRegionRecovery;
    private OcrRegionRouter regionRouter;
    private OcrMultimodalTagger multimodalTagger;
    private OcrTrainedDocumentClassifier documentClassifier;
    private OcrTrainedFieldTagger fieldTagger;
    private long maxDocumentPixels=1_000_000_000L;
    private java.time.Duration timeBudget=java.time.Duration.ofMinutes(10);
    private OcrEngine engine;
    private List<OcrEngine> retries=List.of();
    private OcrOptions options=OcrOptions.quality();
    private OcrImageOptions imageOptions=OcrImageOptions.none();
    private OcrLayoutEngine layoutEngine=new GeometricLayoutEngine();
    private List<OcrTableValidator> validators=List.of();
    private OcrDocumentAnalyzer analyzer=new OcrDocumentAnalyzer();
    private OcrFieldSchema fieldSchema=OcrFieldSchema.none();
    private OcrDocument lastDocument=new OcrDocument(List.of());

    public IntelligentOcrParser() { super(); pages="all"; }
    public IntelligentOcrParser(String filepath) { super(filepath); pages="all"; }
    @Override public IntelligentOcrParser pages(String value) { super.pages(value);return this; }
    public IntelligentOcrParser dpi(float dpi) {
        if(!Float.isFinite(dpi)||dpi<=0)throw new IllegalArgumentException("DPI must be positive and finite");
        renderDpi=dpi;return this;
    }
    /**
     * Allow PDFBox to subsample embedded page images when their source resolution
     * greatly exceeds the requested rendering DPI. This reduces decoding memory
     * without changing the requested page dimensions. Enabled by default;
     * disable for full-source rendering comparisons on sufficiently large heaps.
     * Subsampling is not a hard memory limit and some image types may not benefit.
     */
    public IntelligentOcrParser renderSubsampling(boolean enabled) {
        renderSubsampling=enabled;return this;
    }
    public IntelligentOcrParser language(String value) {
        if(value==null||value.isBlank())throw new IllegalArgumentException("Blank OCR language");
        language=value;return this;
    }
    public IntelligentOcrParser psm(int value) {
        if(value<0||value>13)throw new IllegalArgumentException("Invalid PSM");
        psm=value;return this;
    }
    public IntelligentOcrParser maxPages(int value) {
        if(value<1)throw new IllegalArgumentException("Invalid page budget");
        maxPages=value;return this;
    }
    public IntelligentOcrParser maxDocumentTokens(int value) {
        if(value<1)throw new IllegalArgumentException("Invalid document token budget");
        maxDocumentTokens=value;return this;
    }
    public IntelligentOcrParser pageRecovery(boolean enabled){pageRecovery=enabled;return this;}
    public IntelligentOcrParser neuralRecovery(OcrEngine provider){if(!provider.supportedContent().contains(OcrEngine.Content.MIXED))throw new IllegalArgumentException("Neural recovery provider must support mixed content");neuralRecovery=provider;return this;}
    public IntelligentOcrParser regionRouting(OcrRegionRouter value){regionRouter=Objects.requireNonNull(value);return this;}
    public IntelligentOcrParser multimodalTagger(OcrMultimodalTagger value){multimodalTagger=Objects.requireNonNull(value);return this;}
    public IntelligentOcrParser neuralRegionRecovery(boolean enabled){neuralRegionRecovery=enabled;return this;}
    public IntelligentOcrParser dedicatedMrzRetry(boolean enabled){mrzRetry=enabled;return this;}
    /**
     * Opts into evidence-gated orientation, irregular/nested table
     * reconstruction and verified spatial associations. Set before parsing;
     * original page geometry is preserved. Default and explicitly supplied
     * layout engines retain their previous behavior.
     * @param enabled whether to request advanced spatial reconstruction
     * @return this parser for fluent configuration
     */
    public IntelligentOcrParser advancedLayoutReconstruction(boolean enabled){advancedSpatialLayout=enabled;return this;}
    public IntelligentOcrParser adaptivePreparation(boolean boundary,boolean orientation){autoBoundary=boundary;autoOrientation=orientation;return this;}
    public IntelligentOcrParser maxDocumentPixels(long value){if(value<1)throw new IllegalArgumentException("Invalid document pixel budget");maxDocumentPixels=value;return this;}
    public IntelligentOcrParser timeBudget(java.time.Duration value){
        if(value==null||value.isNegative()||value.isZero()||value.compareTo(java.time.Duration.ofDays(1))>0)throw new IllegalArgumentException("Invalid time budget");
        timeBudget=value;return this;
    }
    public IntelligentOcrParser visualArtifacts(boolean enabled) {visualArtifacts=enabled;return this;}
    public IntelligentOcrParser ocrEngine(OcrEngine value) {engine=Objects.requireNonNull(value);return this;}
    public IntelligentOcrParser retryEngines(List<OcrEngine> value) {retries=List.copyOf(value);return this;}
    public IntelligentOcrParser ocrOptions(OcrOptions value) {options=Objects.requireNonNull(value);return this;}
    public IntelligentOcrParser curvedPageDewarp(boolean enabled){imageOptions=new OcrImageOptions(imageOptions.quarterTurnsClockwise(),imageOptions.normalizeIllumination(),imageOptions.documentCorners(),enabled);return this;}
    public IntelligentOcrParser imagePreparation(OcrImageOptions value) {imageOptions=Objects.requireNonNull(value);return this;}
    public IntelligentOcrParser layoutEngine(OcrLayoutEngine value) {layoutEngine=Objects.requireNonNull(value);return this;}
    public IntelligentOcrParser hierarchicalLayout(){layoutEngine=new OcrHierarchicalLayoutEngine(layoutEngine);return this;}
    public IntelligentOcrParser tableValidators(List<OcrTableValidator> value) {validators=List.copyOf(value);return this;}
    public IntelligentOcrParser fieldAliases(Map<String,String> value) {analyzer=new OcrDocumentAnalyzer(value);return this;}
    public IntelligentOcrParser fieldTagger(OcrTrainedFieldTagger value){fieldTagger=Objects.requireNonNull(value);return this;}
    public IntelligentOcrParser documentClassifier(OcrTrainedDocumentClassifier value){documentClassifier=Objects.requireNonNull(value);return this;}
    public IntelligentOcrParser fieldSchema(OcrFieldSchema value){fieldSchema=Objects.requireNonNull(value);return this;}
    public OcrDocument document() {return lastDocument;}
    /**
     * Reuses the last document's evidence to project strict claims.
     * @return strict projection of the last parsed document
     */
    public com.extractpdf4j.intelligence.DocumentIntelligenceResult intelligence() {return lastDocument.intelligence();}
    /**
     * Runs unified OCR once, then creates the strict evidence-first projection.
     * @return strict projection of the parsed document
     * @throws IOException if input cannot be processed
     */
    public com.extractpdf4j.intelligence.DocumentIntelligenceResult parseIntelligence() throws IOException {return parseDocument().intelligence();}
    /**
     * Reuses the last document for section, field and record interpretation.
     * @return semantic projection, without rerunning OCR
     */
    public com.extractpdf4j.intelligence.SemanticDocumentResult semanticIntelligence(){return lastDocument.semanticIntelligence();}
    /**
     * Parses with the caller's unified OCR configuration, then interprets
     * supported semantic associations.
     * @return semantic projection of the parsed document
     * @throws IOException if input cannot be processed
     */
    public com.extractpdf4j.intelligence.SemanticDocumentResult parseSemanticIntelligence() throws IOException {return parseDocument().semanticIntelligence();}
    public List<OcrEvidence> ocrEvidence() {return lastDocument.pages().stream().map(OcrDocument.Page::evidence).toList();}

    /** Parses PDF files or single-frame PNG/JPEG files. For images, DPI determines coordinate units. */
    public OcrDocument parseDocument() throws IOException {
        lastDocument=new OcrDocument(List.of());
        if(filepath==null)throw new IOException("No input path; supply a PDDocument or BufferedImage");
        Path path=Path.of(filepath);
        String name=path.getFileName().toString().toLowerCase(Locale.ROOT);
        if(name.endsWith(".png")||name.endsWith(".jpg")||name.endsWith(".jpeg")) {
            try(var input=ImageIO.createImageInputStream(path.toFile())){
                if(input==null)throw new IOException("Cannot open image");
                var readers=ImageIO.getImageReaders(input);
                if(!readers.hasNext())throw new IOException("Unsupported image");
                var reader=readers.next();
                try {
                    reader.setInput(input,true,true);
                    checkPixels(reader.getWidth(0),reader.getHeight(0));
                    return parseDocument(reader.read(0),renderDpi);
                } finally {reader.dispose();}
            }
        }
        try(PDDocument pdf=PDDocument.load(path.toFile())) {return parseDocument(pdf);}
    }

    public OcrDocument parseDocument(PDDocument pdf) throws IOException {
        lastDocument=new OcrDocument(List.of());
        List<OcrDocument.Page> result=new ArrayList<>();
        parsePages(pdf,result::add);
        lastDocument=new OcrDocument(result,fieldSchema.validate(result));return lastDocument;
    }
    /** Streams pages to the caller without retaining the whole document in parser memory.
     * If processing fails, already delivered pages remain partial results and the exception is propagated. */
    public void parsePages(PDDocument pdf,java.util.function.Consumer<OcrDocument.Page> consumer) throws IOException {
        Objects.requireNonNull(pdf);Objects.requireNonNull(consumer);
        List<Integer> selected=selectedPages(pdf.getNumberOfPages());
        var renderer=new PDFRenderer(pdf);
        renderer.setSubsamplingAllowed(renderSubsampling);
        int tokenCount=0;long pixels=0;
        long started=System.nanoTime();
        for(int page:selected) {
            checkDeadline(started);
            var crop=pdf.getPage(page-1).getCropBox();
            double width=Math.ceil(crop.getWidth()*renderDpi/72.0),height=Math.ceil(crop.getHeight()*renderDpi/72.0);
            checkPixels(width,height);
            long estimate=(long)(width*height);
            if(estimate>maxDocumentPixels-pixels)throw new IOException("OCR document pixel budget exceeded");
            pixels+=estimate;
            BufferedImage image=renderer.renderImageWithDPI(page-1,renderDpi,ImageType.GRAY);
            try {
                var result=recognizePage(image,page,renderDpi,started,pdf);
                if(result.observationCount()>maxDocumentTokens-tokenCount)throw new IOException("OCR document token budget exceeded");
                tokenCount+=result.observationCount();
                consumer.accept(result);
            } finally {image.flush();}
        }
    }
    public OcrDocument parseDocument(BufferedImage image,double sourceDpi) throws IOException {
        lastDocument=new OcrDocument(List.of());
        Objects.requireNonNull(image);
        checkPixels(image.getWidth(),image.getHeight());
        if((long)image.getWidth()*image.getHeight()>maxDocumentPixels)throw new IOException("OCR document pixel budget exceeded");
        if(selectedPages(1).isEmpty())return lastDocument;
        var result=recognizePage(image,1,sourceDpi,System.nanoTime(),null);
        if(result.observationCount()>maxDocumentTokens)throw new IOException("OCR document token budget exceeded");
        lastDocument=new OcrDocument(List.of(result),fieldSchema.validate(List.of(result)));
        return lastDocument;
    }
    private OcrDocument.Page recognizePage(BufferedImage image,int pageNumber,double dpi,long started,PDDocument pdf)throws IOException {
        checkDeadline(started);
        var decision=autoBoundary==null
                ? OcrAdaptivePreparation.proposePhotograph(image,imageOptions)
                : OcrAdaptivePreparation.propose(image,imageOptions,autoBoundary,autoOrientation);
        checkDeadline(started);
        var provider=engine==null?OcrEngines.forContent(options.content()):engine;
        String pageLanguage=language;
        var preparationNotes=new ArrayList<>(decision.transformations());
        if(language.equalsIgnoreCase("auto")) {
            if(!provider.id().equals("tesseract"))throw new IOException("Automatic script routing requires the Tesseract printed provider; configure neural model language explicitly");
            var routing=OcrScriptRouting.route(image);pageLanguage=routing.language();preparationNotes.add(routing.note());checkDeadline(started);
        }
        final String selectedLanguage=pageLanguage;
        var effectiveLayout=advancedSpatialLayout&&layoutEngine instanceof GeometricLayoutEngine
                ?new SpatialLayoutReconstruction(layoutEngine):layoutEngine;
        boolean spatialOrientation=advancedSpatialLayout&&(autoBoundary==null||autoOrientation)
                &&decision.options().quarterTurnsClockwise()==0;
        if(advancedSpatialLayout)preparationNotes.add("Advanced spatial/layout reconstruction enabled");
        var pipeline=new OcrPipeline(provider,retries,options,effectiveLayout,decision.options(),validators,false,spatialOrientation);
        var evidence=pipeline.recognize(image,pageNumber,dpi,selectedLanguage,psm).evidence();
        checkDeadline(started);
        var spatialRotation=evidence.warnings().stream().filter(w->w.startsWith("Spatial orientation:")).findFirst();
        spatialRotation.ifPresent(preparationNotes::add);
        var page=analyzer.analyze(evidence).withPreparation(preparationNotes);
        boolean orientationAttempted=false;
        if(spatialOrientation&&spatialRotation.isEmpty()&&pageRecovery&&autoBoundary==null){
            var oriented=OcrPageOrientationRecovery.recover(image,dpi,page,provider,options,decision.options(),effectiveLayout,
                    validators,analyzer,selectedLanguage,psm,()->checkDeadline(started));
            preparationNotes.addAll(oriented.notes());
            page=oriented.page().withRecovery(oriented.attempts()).withPreparation(preparationNotes);
            orientationAttempted=oriented.attempted();
        }
        if(pageRecovery&&spatialRotation.isEmpty()&&!orientationAttempted) {
            var recovered=OcrPageRecovery.recover(image,dpi,page,provider,neuralRecovery,options,decision.options(),effectiveLayout,validators,analyzer,selectedLanguage,psm,()->checkDeadline(started));
            var notes=new ArrayList<>(preparationNotes);notes.addAll(recovered.notes());
            page=recovered.page().withRecovery(recovered.attempts()).withPreparation(notes);
        }
        if(advancedSpatialLayout&&options.content()==OcrEngine.Content.PRINTED&&
                OcrPageOrientationRecovery.requiresIndependentReview(page.evidence())){
            var notes=new ArrayList<>(page.preparation());
            notes.add("Advanced page evidence unresolved: insufficient reliable word observations");
            page=page.withPreparation(notes);
        }
        if(advancedSpatialLayout&&options.content()==OcrEngine.Content.PRINTED)
            page=OcrPrintedCellConsensus.recover(image,dpi,page,provider,selectedLanguage,analyzer,()->checkDeadline(started));
        if(pdf!=null&&advancedSpatialLayout&&options.content()==OcrEngine.Content.PRINTED)
            page=OcrNativeWordConsensus.recover(pdf,page,analyzer,()->checkDeadline(started));
        if(regionRouter!=null)page=regionRouter.recover(image,dpi,page,options.content(),selectedLanguage,analyzer,()->checkDeadline(started));
        else if(neuralRegionRecovery&&neuralRecovery!=null)page=OcrRegionRecovery.recover(image,dpi,page,neuralRecovery,selectedLanguage,analyzer,()->checkDeadline(started));
        if(visualArtifacts)page=page.withArtifacts(OcrVisualArtifacts.detect(image,dpi,page.evidence()));
        if(mrzRetry) {
            checkDeadline(started);
            try {
                var candidate=OcrMrzRetry.tryRead(image,dpi,page,provider,options.maxPixels());
                if(candidate.isPresent())page=page.withMrzRetry(candidate.get());
            } catch(IOException e) {
                if(Thread.currentThread().isInterrupted())throw e;
                var notes=new ArrayList<>(page.preparation());notes.add("Dedicated MRZ retry failed; primary evidence retained");
                page=page.withPreparation(notes);
            }
        }
        if(documentClassifier!=null)page=documentClassifier.suggest(page);
        if(fieldTagger!=null)page=fieldTagger.suggest(page);
        if(multimodalTagger!=null){checkDeadline(started);page=multimodalTagger.suggest(image,dpi,page);}
        checkDeadline(started);return page;
    }
    private void checkDeadline(long started)throws IOException {
        if(Thread.currentThread().isInterrupted())throw new java.io.InterruptedIOException("OCR cancelled");
        if(System.nanoTime()-started>timeBudget.toNanos())throw new IOException("OCR document time budget exceeded");
    }
    private void checkPixels(double width,double height)throws IOException {
        if(!Double.isFinite(width*height)||width<=0||height<=0||width*height>options.maxPixels())
            throw new IOException("Page exceeds OCR pixel budget; reduce DPI or resize image");
    }
    // Bound page-range expansion before allocation; repeated pages are processed once.
    private List<Integer> selectedPages(int count)throws IOException {
        if(pages==null||pages.isBlank()||pages.equalsIgnoreCase("all")) {
            if(count>maxPages)throw new IOException("OCR page budget exceeded; select a page range");
            return IntStream.rangeClosed(1,count).boxed().toList();
        }
        Set<Integer> result=new LinkedHashSet<>();
        for(String part:pages.split(",",-1)) {
            String[] limits=part.strip().split("-", -1);
            try {
                if(limits.length>2)throw new NumberFormatException();
                int a=Integer.parseInt(limits[0].strip()),b=limits.length==1?a:Integer.parseInt(limits[1].strip());
                if(a<1||b<a||b>count)throw new NumberFormatException();
                if((long)b-a+1>maxPages)throw new IOException("OCR page budget exceeded");
                for(long p=a;p<=b;p++) {
                    result.add((int)p);if(result.size()>maxPages)throw new IOException("OCR page budget exceeded");
                }
            } catch(NumberFormatException e) {throw new IOException("Invalid OCR page selection",e);}
        }
        return List.copyOf(result);
    }
    @Override public List<Table> parse() throws IOException {return parseDocument().tables();}
    @Override public List<Table> parse(PDDocument document)throws IOException {return parseDocument(document).tables();}
    @Override protected List<Table> parsePage(int page)throws IOException {
        String prior=pages;
        try {pages=page==-1?"all":Integer.toString(page);return parse();}
        finally {pages=prior;}
    }
    @Override protected int pagesProcessedCount() {return lastDocument.pages().size();}
    @Override protected ParserSelection parserSelection() {return ParserSelection.OCR;}
    @Override public ExtractionResult parseResult() throws IOException {
        var result=super.parseResult();
        return new ExtractionResult(result.tables(),result.diagnostics(),lastDocument);
    }
}
