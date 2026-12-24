package prova.galeria;
import android.content.*;
import android.database.*;
import android.net.Uri;
import android.os.ParcelFileDescriptor;
import java.io.*;
/** Nome que começa com "nuvem" vem só como fluxo, sem tamanho (como um app de nuvem). */
public class Arquivos extends ContentProvider {
  public boolean onCreate() { return true; }
  public String getType(Uri u) { return "image/jpeg"; }
  public Uri insert(Uri u, ContentValues v) { return null; }
  public int delete(Uri u, String s, String[] a) { return 0; }
  public int update(Uri u, ContentValues v, String s, String[] a) { return 0; }
  private byte[] ler(Uri u) throws IOException {
    try (InputStream e = getContext().getAssets().open(u.getLastPathSegment())) {
      ByteArrayOutputStream s = new ByteArrayOutputStream(); byte[] b = new byte[65536]; int n;
      while ((n = e.read(b)) > 0) s.write(b, 0, n);
      return s.toByteArray();
    }
  }
  public Cursor query(Uri u, String[] p, String s, String[] a, String o) {
    String nome = u.getLastPathSegment(); boolean nuvem = nome.startsWith("nuvem");
    MatrixCursor c = new MatrixCursor(new String[]{"_display_name", "_size"});
    try { c.addRow(new Object[]{nome, nuvem ? null : (Object) Long.valueOf(ler(u).length)}); } catch (IOException e) { return null; }
    return c;
  }
  public ParcelFileDescriptor openFile(Uri u, String m) throws FileNotFoundException {
    try {
      final byte[] d = ler(u);
      if (u.getLastPathSegment().startsWith("nuvem")) return openPipeHelper(u, "image/jpeg", null, d, new PipeDataWriter<byte[]>() {
        public void writeDataToPipe(ParcelFileDescriptor f, Uri x, String t, android.os.Bundle b, byte[] q) {
          try (OutputStream s = new FileOutputStream(f.getFileDescriptor())) { s.write(q); } catch (IOException e) { }
        }});
      File f = new File(getContext().getCacheDir(), u.getLastPathSegment());
      try (OutputStream s = new FileOutputStream(f)) { s.write(d); }
      return ParcelFileDescriptor.open(f, ParcelFileDescriptor.MODE_READ_ONLY);
    } catch (IOException e) { throw new FileNotFoundException(e.toString()); }
  }
}
