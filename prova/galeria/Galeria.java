package prova.galeria;
import android.app.Activity;
import android.content.*;
import android.net.Uri;
import android.os.Bundle;
import java.util.ArrayList;
/** Galeria de mentira: compartilha arquivos do jeito que um app de verdade faz (permissão só pela Intent). */
public class Galeria extends Activity {
  @Override protected void onCreate(Bundle b) {
    super.onCreate(b);
    String[] nomes = getIntent().getStringExtra("nomes").split(",");
    ArrayList<Uri> uris = new ArrayList<>();
    for (String n : nomes) uris.add(Uri.parse("content://prova.galeria/" + n));
    Intent i = new Intent(uris.size() == 1 ? Intent.ACTION_SEND : Intent.ACTION_SEND_MULTIPLE);
    i.setClassName("tv.sofaly.phone", "br.paulo.onetv.celular.TvsActivity");
    i.setType("image/jpeg");
    if (uris.size() == 1) i.putExtra(Intent.EXTRA_STREAM, uris.get(0)); else i.putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris);
    i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
    if (getIntent().getBooleanExtra("tarefa", false)) i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);   // o QR chega na mesma tela depois
    startActivity(i); finish();
  }
}
