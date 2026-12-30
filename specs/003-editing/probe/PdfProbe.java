import org.apache.pdfbox.pdmodel.*; import org.apache.pdfbox.pdmodel.common.*; import org.apache.pdfbox.pdmodel.font.*; import org.apache.pdfbox.pdmodel.graphics.color.*; import org.apache.pdfbox.pdmodel.interactive.annotation.*; import org.apache.pdfbox.pdmodel.interactive.form.*; import org.apache.pdfbox.cos.*; import org.apache.pdfbox.rendering.*; import org.apache.pdfbox.multipdf.*; import org.apache.pdfbox.text.*; import org.apache.pdfbox.io.*;
import java.io.*; import java.nio.file.*; import java.util.*;
public class PdfProbe {
 static PDColor rgb(double r,double g,double b){return new PDColor(new float[]{(float)r,(float)g,(float)b},PDDeviceRGB.INSTANCE);}
 /** Run: java -cp pdfbox-app-2.0.27.jar PdfProbe.java <onest.ttf>, in an empty folder. PDFBox 2.0.27 is what PdfBox-Android ports. */
 public static void main(String[] a) throws Exception { String onest=a[0];
  File f=new File("in.pdf");
  try(PDDocument d=new PDDocument()){ PDFont font=PDType0Font.load(d,new FileInputStream(onest),false);
   PDAcroForm form=new PDAcroForm(d); d.getDocumentCatalog().setAcroForm(form); PDResources r=new PDResources(); COSName fn=r.add(font); r.put(COSName.getPDFName("Helv"),PDType1Font.HELVETICA); form.setDefaultResources(r); form.setDefaultAppearance("/Helv 12 Tf 0 g");
   for(int i=0;i<5;i++){ PDPage p=new PDPage(PDRectangle.A4); d.addPage(p); try(PDPageContentStream c=new PDPageContentStream(d,p)){c.beginText();c.setFont(font,14);c.newLineAtOffset(60,700);c.showText("Страница "+(i+1)+". Договор аренды квартиры");c.endText();}}
   PDTextField t=new PDTextField(form); t.setPartialName("date"); t.setDefaultAppearance("/Helv 12 Tf 0 g"); form.getFields().add(t); PDAnnotationWidget w=t.getWidgets().get(0); w.setRectangle(new PDRectangle(60,600,200,20)); w.setPage(d.getPage(0)); w.setPrinted(true); d.getPage(0).getAnnotations().add(w); d.save(f);
  }
  byte[] orig=Files.readAllBytes(f.toPath()); long t0=System.nanoTime();
  try(PDDocument d=PDDocument.load(f,MemoryUsageSetting.setupTempFileOnly())){
   PDPage p=d.getPage(0); List<PDAnnotation> L=p.getAnnotations();
   PDAnnotationTextMarkup h=new PDAnnotationTextMarkup(PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT); h.setRectangle(new PDRectangle(60,695,120,18)); h.setQuadPoints(new float[]{60,713,180,713,60,695,180,695}); h.setColor(rgb(1,.85,.42)); h.setContents(""); h.constructAppearances(d); L.add(h);
   PDAnnotationTextMarkup u=new PDAnnotationTextMarkup(PDAnnotationTextMarkup.SUB_TYPE_UNDERLINE); u.setRectangle(new PDRectangle(190,695,60,18)); u.setQuadPoints(new float[]{190,713,250,713,190,695,250,695}); u.setColor(rgb(.75,.2,.2)); u.constructAppearances(d); L.add(u);
   PDAnnotationMarkup ink=new PDAnnotationMarkup(); ink.getCOSObject().setName(COSName.SUBTYPE,"Ink"); ink.setInkList(new float[][]{{100,500,150,540,200,500,250,540}}); ink.setRectangle(new PDRectangle(95,495,160,50)); ink.setColor(rgb(.12,.25,.66)); PDBorderStyleDictionary bs=new PDBorderStyleDictionary(); bs.setWidth(4); ink.setBorderStyle(bs); ink.constructAppearances(d); L.add(ink);
   PDAnnotationText n=new PDAnnotationText(); n.setRectangle(new PDRectangle(300,640,20,20)); n.setContents("Уточнить у Ирины Павловны"); n.setColor(rgb(1,.85,.42)); n.constructAppearances(d); L.add(n);
   // Free text and signature: our own appearance streams, because PDFBox writes free text in Helvetica, without Cyrillic
   PDFont own=PDType0Font.load(d,new FileInputStream(onest),false); PDAnnotationRubberStamp st=new PDAnnotationRubberStamp(); st.setRectangle(new PDRectangle(300,300,200,60)); PDAppearanceStream as=new PDAppearanceStream(d); as.setBBox(new PDRectangle(200,60)); as.setResources(new PDResources());
   try(PDPageContentStream c=new PDPageContentStream(d,as)){c.setStrokingColor(0.12f,0.25f,0.66f);c.setLineWidth(2);c.moveTo(5,5);c.curveTo(40,60,60,0,100,40);c.stroke();c.beginText();c.setFont(own,16);c.newLineAtOffset(5,40);c.showText("Домофон: код 1408К, Їжак");c.endText();}
   PDAppearanceDictionary ap=new PDAppearanceDictionary(); ap.setNormalAppearance(as); st.setAppearance(ap); L.add(st);
   PDFont font=PDType0Font.load(d,new FileInputStream(onest),false); PDAcroForm form=d.getDocumentCatalog().getAcroForm();
   PDTextField t=(PDTextField)form.getField("date"); 
   try{ t.setValue("Киев, 01.01.2027"); System.out.println("form ascii font ok?"); }catch(Exception e){ System.out.println("default font fails: "+e.getMessage()); }
   COSName fn=form.getDefaultResources().add(font); t.setDefaultAppearance("/"+fn.getName()+" 12 Tf 0 g"); t.setValue("Киев, 01.01.2027");
   for(COSDictionary o: new COSDictionary[]{p.getCOSObject(),t.getCOSObject(),form.getCOSObject(),form.getDefaultResources().getCOSObject(),d.getDocumentCatalog().getCOSObject()}) o.setNeedToBeUpdated(true);
   COSBase fr=form.getDefaultResources().getCOSObject().getDictionaryObject(COSName.FONT); ((COSDictionary)fr).setNeedToBeUpdated(true); L=p.getAnnotations(); COSBase an=p.getCOSObject().getDictionaryObject(COSName.ANNOTS); ((COSArray)an).setNeedToBeUpdated(true); for(PDAnnotation x:L) x.getCOSObject().setNeedToBeUpdated(true);
   try(OutputStream o=new FileOutputStream("inc.pdf")){d.saveIncremental(o);}
  }
  byte[] inc=Files.readAllBytes(Path.of("inc.pdf")); System.out.printf("incremental: %d -> %d bytes, original bytes intact: %b, %.0f ms%n",orig.length,inc.length,Arrays.equals(orig,Arrays.copyOf(inc,orig.length)),(System.nanoTime()-t0)/1e6);
  try(PDDocument d=PDDocument.load(new File("inc.pdf"))){ System.out.println("annots "+d.getPage(0).getAnnotations().size()+" value "+d.getDocumentCatalog().getAcroForm().getField("date").getValueAsString()); javax.imageio.ImageIO.write(new PDFRenderer(d).renderImageWithDPI(0,72),"png",new File("inc.png"));
   d.getPage(1).setRotation(90); PDPage p2=d.getPage(2); d.getPages().remove(p2); PDPage p4=d.getPage(3); d.getPages().remove(p4); d.getPages().insertBefore(p4,d.getPage(0));
   try(PDDocument o=PDDocument.load(f)){ PDPage im=d.importPage(o.getPage(3)); im.setResources(o.getPage(3).getResources()); d.save("pages.pdf"); } }
  try(PDDocument d=PDDocument.load(new File("pages.pdf"))){ for(int i=1;i<=d.getNumberOfPages();i++){PDFTextStripper s=new PDFTextStripper(); s.setStartPage(i); s.setEndPage(i); System.out.println(i+": rot "+d.getPage(i-1).getRotation()+" "+s.getText(d).trim().replace("\r\n"," | "));}}
 }}
