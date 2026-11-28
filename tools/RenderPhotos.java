import me.josema.horror.lore.PhotoArt;
import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.io.File;
public class Render {
  public static void main(String[] a) throws Exception {
    BufferedImage sheet = new BufferedImage(128*4*3+30, 128*3, BufferedImage.TYPE_INT_RGB);
    int i=0;
    for (PhotoArt.Info inf : PhotoArt.ALL) {
      BufferedImage im = PhotoArt.image(inf.key());
      ImageIO.write(im, "png", new File(inf.key()+".png"));
      BufferedImage big = new BufferedImage(512,512,BufferedImage.TYPE_INT_RGB);
      for (int x=0;x<512;x++) for(int y=0;y<512;y++) big.setRGB(x,y,im.getRGB(x/4,y/4));
      ImageIO.write(big, "png", new File(inf.key()+"@4x.png"));
      for (int x=0;x<384;x++) for(int y=0;y<384;y++) sheet.setRGB(i*394+x,y,im.getRGB(x/3,y/3));
      i++;
    }
    ImageIO.write(sheet,"png",new File("sheet.png"));
  }
}
