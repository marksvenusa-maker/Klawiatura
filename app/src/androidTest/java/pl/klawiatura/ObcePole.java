package pl.klawiatura;

import android.app.Activity;
import android.os.Bundle;
import android.text.Editable;
import android.text.InputType;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

/**
 * Udaje w testach inną aplikację, do której wkleja się tekst. Nad polem pokazuje jego długość i skrót.
 * W Javie, bo działa w osobnym procesie, w którym nie ma bibliotek Kotlina.
 */
public class ObcePole extends Activity {
    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        TextView status = new TextView(this);
        status.setText(opis(""));
        EditText field = new EditText(this);
        field.setId(View.generateViewId());
        field.setGravity(Gravity.TOP);
        // Bez sprawdzania pisowni: przy milionach znaków zajmuje minuty i zasłania wynik wklejania
        field.setInputType(InputType.TYPE_CLASS_TEXT | InputType.TYPE_TEXT_FLAG_MULTI_LINE
                | InputType.TYPE_TEXT_FLAG_NO_SUGGESTIONS);
        field.addTextChangedListener(new TextWatcher() {
            @Override public void beforeTextChanged(CharSequence s, int start, int count, int after) { }
            @Override public void onTextChanged(CharSequence s, int start, int before, int count) { }
            @Override public void afterTextChanged(Editable s) { status.setText(opis(s.toString())); }
        });
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.addView(status);
        root.addView(field, new LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));
        setContentView(root);
        field.requestFocus();
    }

    public static String opis(String s) {
        return "znaki=" + s.length() + " skrot=" + s.hashCode();
    }
}
