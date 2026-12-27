package com.tirion.ember;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Context;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.TypedValue;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Calm, plain-English Family Status screen for Ember Android.
 * Displays watched Graphein and Hearth devices with zero-knowledge on-device decryption.
 */
public final class MainActivity extends Activity {
    private static final int BG_DARK = 0xFF111318;
    private static final int SURFACE = 0xFF1B1F28;
    private static final int BORDER = 0xFF2D3342;
    private static final int TEXT_PRIMARY = 0xFFF2F4F8;
    private static final int TEXT_SECONDARY = 0xFFA2ABB9;
    private static final int ACCENT = 0xFFF08A3E;
    private static final int GREEN_BG = 0xFF163524;
    private static final int GREEN_FG = 0xFF5EE397;
    private static final int YELLOW_BG = 0xFF3A2F12;
    private static final int YELLOW_FG = 0xFFF5C451;
    private static final int RED_BG = 0xFF3D1A1E;
    private static final int RED_FG = 0xFFFF7B85;

    private EmberRepository repo;
    private LinearLayout cardsContainer;
    private TextView pushBannerText;
    private Button pushActionBtn;
    private TextView statusFooter;
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final ExecutorService bg = Executors.newSingleThreadExecutor();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        repo = new EmberRepository(this);
        EmberNotifier.ensureChannels(this);
        EmberPollJobService.schedule(this);

        if (Build.VERSION.SDK_INT >= 33
                && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[] { Manifest.permission.POST_NOTIFICATIONS }, 101);
        }

        setContentView(buildRootView());
        renderCards(repo.loadCachedCards());
        updatePushBanner();
        triggerRefresh();
    }

    @Override
    protected void onResume() {
        super.onResume();
        updatePushBanner();
        triggerRefresh();
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        bg.shutdownNow();
    }

    private int dp(int v) {
        return Math.round(TypedValue.applyDimension(
                TypedValue.COMPLEX_UNIT_DIP, v, getResources().getDisplayMetrics()));
    }

    private GradientDrawable roundedBox(int fill, int stroke, int radiusDp) {
        GradientDrawable gd = new GradientDrawable();
        gd.setColor(fill);
        gd.setCornerRadius(dp(radiusDp));
        if (stroke != 0) gd.setStroke(dp(1), stroke);
        return gd;
    }

    private View buildRootView() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(BG_DARK);
        root.setPadding(dp(16), dp(20), dp(16), dp(16));

        // Header bar
        LinearLayout header = new LinearLayout(this);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        LinearLayout titleCol = new LinearLayout(this);
        titleCol.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(this);
        title.setText("Ember");
        title.setTextColor(TEXT_PRIMARY);
        title.setTextSize(TypedValue.COMPLEX_UNIT_SP, 24);
        title.setTypeface(Typeface.DEFAULT_BOLD);
        TextView sub = new TextView(this);
        sub.setText("Encrypted family status");
        sub.setTextColor(TEXT_SECONDARY);
        sub.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        titleCol.addView(title);
        titleCol.addView(sub);
        header.addView(titleCol, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        Button refreshBtn = makeButton("Refresh", SURFACE, TEXT_PRIMARY);
        refreshBtn.setOnClickListener(v -> triggerRefresh());
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        rlp.setMarginEnd(dp(8));
        header.addView(refreshBtn, rlp);

        Button addBtn = makeButton("+ Add", ACCENT, 0xFF111318);
        addBtn.setOnClickListener(v -> showAddDeviceDialog());
        header.addView(addBtn);
        root.addView(header);

        // Instant alerts (UnifiedPush) banner
        LinearLayout pushBox = new LinearLayout(this);
        pushBox.setOrientation(LinearLayout.HORIZONTAL);
        pushBox.setGravity(Gravity.CENTER_VERTICAL);
        pushBox.setBackground(roundedBox(SURFACE, BORDER, 10));
        pushBox.setPadding(dp(12), dp(10), dp(12), dp(10));
        LinearLayout.LayoutParams pblp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        pblp.topMargin = dp(14);
        pblp.bottomMargin = dp(12);

        pushBannerText = new TextView(this);
        pushBannerText.setTextColor(TEXT_SECONDARY);
        pushBannerText.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        pushBox.addView(pushBannerText, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        pushActionBtn = makeButton("Enable", SURFACE, ACCENT);
        pushActionBtn.setOnClickListener(v -> enableUnifiedPush());
        pushBox.addView(pushActionBtn);
        root.addView(pushBox, pblp);

        // Scrollable family device cards
        ScrollView scroll = new ScrollView(this);
        cardsContainer = new LinearLayout(this);
        cardsContainer.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(cardsContainer, new ScrollView.LayoutParams(
                ScrollView.LayoutParams.MATCH_PARENT, ScrollView.LayoutParams.WRAP_CONTENT));
        root.addView(scroll, new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, 0, 1f));

        statusFooter = new TextView(this);
        statusFooter.setTextColor(TEXT_SECONDARY);
        statusFooter.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        statusFooter.setPadding(0, dp(8), 0, 0);
        root.addView(statusFooter);

        return root;
    }

    private Button makeButton(String label, int bgColor, int textColor) {
        Button b = new Button(this);
        b.setText(label);
        b.setAllCaps(false);
        b.setTextColor(textColor);
        b.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        b.setTypeface(Typeface.DEFAULT_BOLD);
        b.setBackground(roundedBox(bgColor, BORDER, 8));
        b.setPadding(dp(12), dp(6), dp(12), dp(6));
        b.setMinHeight(dp(36));
        b.setMinimumHeight(dp(36));
        b.setMinimumWidth(0);
        b.setMinWidth(0);
        return b;
    }

    private void updatePushBanner() {
        String ep = repo.getUnifiedPushEndpoint();
        List<String> dists = UnifiedPushHelper.findDistributors(this);
        if (ep != null && !ep.isEmpty()) {
            pushBannerText.setText("Instant alerts on (UnifiedPush). Background check every 15m.");
            pushActionBtn.setVisibility(View.GONE);
        } else if (!dists.isEmpty()) {
            pushBannerText.setText("UnifiedPush ready (" + dists.get(0) + ") for instant email alerts.");
            pushActionBtn.setVisibility(View.VISIBLE);
        } else {
            pushBannerText.setText("Background check every 15m. Install ntfy for instant (1-2s) alerts.");
            pushActionBtn.setVisibility(View.GONE);
        }
    }

    private void enableUnifiedPush() {
        List<String> dists = UnifiedPushHelper.findDistributors(this);
        if (dists.isEmpty()) {
            Toast.makeText(this, "Install ntfy or another UnifiedPush app first.", Toast.LENGTH_LONG).show();
            return;
        }
        String pkg = dists.get(0);
        repo.setUnifiedPushDistributor(pkg);
        UnifiedPushHelper.register(this, pkg, repo.getOrCreateSubId());
        statusFooter.setText("Connecting to " + pkg + " for instant alerts...");
    }

    private void triggerRefresh() {
        statusFooter.setText("Checking family status...");
        bg.execute(() -> {
            List<EmberRepository.MemberCard> cards = repo.refreshAll(true);
            mainHandler.post(() -> {
                renderCards(cards);
                statusFooter.setText(cards.isEmpty()
                        ? "No family devices added yet."
                        : "Updated " + cards.size() + (cards.size() == 1 ? " device." : " devices."));
                updatePushBanner();
            });
        });
    }

    private void renderCards(List<EmberRepository.MemberCard> cards) {
        cardsContainer.removeAllViews();
        if (cards.isEmpty()) {
            TextView empty = new TextView(this);
            empty.setText("Tap \"+ Add\" and paste an ember-v1 pairing code from a family member's Graphein or Hearth app.\n\nYou will only see their encrypted status summary — never email contents, subjects, or senders.");
            empty.setTextColor(TEXT_SECONDARY);
            empty.setTextSize(TypedValue.COMPLEX_UNIT_SP, 14);
            empty.setBackground(roundedBox(SURFACE, BORDER, 12));
            empty.setPadding(dp(16), dp(16), dp(16), dp(16));
            cardsContainer.addView(empty);
            return;
        }

        for (EmberRepository.MemberCard c : cards) {
            cardsContainer.addView(buildCardView(c));
        }
    }

    private View buildCardView(EmberRepository.MemberCard c) {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setBackground(roundedBox(SURFACE, BORDER, 12));
        card.setPadding(dp(14), dp(14), dp(14), dp(14));
        LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        clp.bottomMargin = dp(10);
        card.setLayoutParams(clp);

        // Top row: Device name + [App] badge + status pill
        LinearLayout top = new LinearLayout(this);
        top.setOrientation(LinearLayout.HORIZONTAL);
        top.setGravity(Gravity.CENTER_VERTICAL);

        TextView name = new TextView(this);
        name.setText(c.deviceName);
        name.setTextColor(TEXT_PRIMARY);
        name.setTextSize(TypedValue.COMPLEX_UNIT_SP, 16);
        name.setTypeface(Typeface.DEFAULT_BOLD);
        top.addView(name);

        TextView appPill = new TextView(this);
        appPill.setText("graphein".equals(c.app) ? "Graphein" : "Hearth");
        appPill.setTextColor(TEXT_SECONDARY);
        appPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 11);
        appPill.setBackground(roundedBox(BG_DARK, BORDER, 6));
        appPill.setPadding(dp(7), dp(2), dp(7), dp(2));
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT);
        alp.setMarginStart(dp(8));
        top.addView(appPill, alp);

        View spacer = new View(this);
        top.addView(spacer, new LinearLayout.LayoutParams(0, 1, 1f));

        int pillBg = YELLOW_BG;
        int pillFg = YELLOW_FG;
        if (c.cold || "red".equals(c.statusColor)) {
            pillBg = RED_BG;
            pillFg = RED_FG;
        } else if ("green".equals(c.statusColor)) {
            pillBg = GREEN_BG;
            pillFg = GREEN_FG;
        }
        TextView statusPill = new TextView(this);
        statusPill.setText(c.statusLabel);
        statusPill.setTextColor(pillFg);
        statusPill.setTextSize(TypedValue.COMPLEX_UNIT_SP, 12);
        statusPill.setTypeface(Typeface.DEFAULT_BOLD);
        statusPill.setBackground(roundedBox(pillBg, 0, 999));
        statusPill.setPadding(dp(10), dp(4), dp(10), dp(4));
        top.addView(statusPill);
        card.addView(top);

        // Headline + age
        TextView headline = new TextView(this);
        StringBuilder h = new StringBuilder();
        if (c.headline != null && !c.headline.isEmpty()) h.append(c.headline);
        if (c.ageLabel != null && !c.ageLabel.isEmpty()) {
            if (h.length() > 0) h.append(" · ");
            h.append(c.ageLabel);
        }
        if (c.error != null && !c.error.isEmpty()) {
            if (h.length() > 0) h.append(" · ");
            h.append(c.error);
        }
        headline.setText(h.toString());
        headline.setTextColor(TEXT_SECONDARY);
        headline.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
        headline.setPadding(0, dp(8), 0, 0);
        card.addView(headline);

        for (String alert : c.alertTitles) {
            TextView at = new TextView(this);
            at.setText("• " + alert);
            at.setTextColor(TEXT_PRIMARY);
            at.setTextSize(TypedValue.COMPLEX_UNIT_SP, 13);
            at.setPadding(0, dp(4), 0, 0);
            card.addView(at);
        }

        // Remove action
        LinearLayout actions = new LinearLayout(this);
        actions.setOrientation(LinearLayout.HORIZONTAL);
        actions.setGravity(Gravity.END);
        actions.setPadding(0, dp(10), 0, 0);
        Button removeBtn = makeButton("Remove", BG_DARK, TEXT_SECONDARY);
        removeBtn.setOnClickListener(v -> confirmRemove(c));
        actions.addView(removeBtn);
        card.addView(actions);

        return card;
    }

    private void confirmRemove(EmberRepository.MemberCard c) {
        new AlertDialog.Builder(this)
                .setTitle("Remove " + c.deviceName + "?")
                .setMessage("This phone will stop checking this device's status.")
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Remove", (d, w) -> bg.execute(() -> {
                    repo.removeMember(c.deviceId);
                    List<EmberRepository.MemberCard> left = repo.loadCachedCards();
                    mainHandler.post(() -> renderCards(left));
                }))
                .show();
    }

    private void showAddDeviceDialog() {
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(dp(20), dp(12), dp(20), dp(4));

        TextView hint = new TextView(this);
        hint.setText("Paste the ember-v1 pairing code from Graphein or Hearth:");
        body.addView(hint);

        EditText codeInput = new EditText(this);
        codeInput.setHint("ember-v1:...");
        codeInput.setSingleLine(false);
        codeInput.setMaxLines(4);
        body.addView(codeInput);

        Button pasteBtn = new Button(this);
        pasteBtn.setText("Paste from clipboard");
        pasteBtn.setAllCaps(false);
        pasteBtn.setOnClickListener(v -> {
            ClipboardManager cm = (ClipboardManager) getSystemService(Context.CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()) {
                ClipData cd = cm.getPrimaryClip();
                if (cd != null && cd.getItemCount() > 0 && cd.getItemAt(0).getText() != null) {
                    codeInput.setText(cd.getItemAt(0).getText().toString().trim());
                }
            }
        });
        body.addView(pasteBtn);

        TextView coldLabel = new TextView(this);
        coldLabel.setText("Mark as gone cold if quiet for:");
        coldLabel.setPadding(0, dp(12), 0, dp(4));
        body.addView(coldLabel);

        RadioGroup rg = new RadioGroup(this);
        rg.setOrientation(RadioGroup.HORIZONTAL);
        RadioButton rb6 = new RadioButton(this);
        rb6.setText("6h");
        rb6.setTag(6L);
        RadioButton rb24 = new RadioButton(this);
        rb24.setText("24h");
        rb24.setTag(24L);
        rb24.setChecked(true);
        RadioButton rb48 = new RadioButton(this);
        rb48.setText("48h");
        rb48.setTag(48L);
        rg.addView(rb6);
        rg.addView(rb24);
        rg.addView(rb48);
        body.addView(rg);

        new AlertDialog.Builder(this)
                .setTitle("Watch a family device")
                .setView(body)
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Add device", (d, w) -> {
                    String code = codeInput.getText().toString().trim();
                    long hours = 24L;
                    int checkedId = rg.getCheckedRadioButtonId();
                    View checked = rg.findViewById(checkedId);
                    if (checked != null && checked.getTag() instanceof Long) {
                        hours = (Long) checked.getTag();
                    }
                    final long finalHours = hours;
                    bg.execute(() -> {
                        String err = repo.addMember(code, finalHours);
                        mainHandler.post(() -> {
                            if (err != null) {
                                Toast.makeText(this, err, Toast.LENGTH_LONG).show();
                            } else {
                                triggerRefresh();
                            }
                        });
                    });
                })
                .show();
    }
}
