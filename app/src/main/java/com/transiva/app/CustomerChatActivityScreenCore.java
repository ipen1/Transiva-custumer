package com.transiva.app;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONObject;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;
class CustomerChatActivityScreenCore extends CustomerAdaptiveActivity {
    protected CustomerPullRefreshLayout pullRefresh;



    protected final CustomerLifecycleNetworkScope networkScope =
            new CustomerLifecycleNetworkScope();


    protected static final String BASE_URL =
            "https://transiva.my.id/";

    protected static final String CONVERSATIONS_URL =
            BASE_URL
                    + "server/get_customer_conversations.php";

    protected static final String IMAGE_PREFIX =
            "[[IMAGE]]";

    protected static final String IMAGE_V2_PREFIX =
            "[[IMAGE2]]";

    protected final Handler mainHandler =
            new Handler(Looper.getMainLooper());

    protected final List<JSONObject> conversations =
            new ArrayList<>();

    protected LinearLayout content;
    protected LinearLayout listBox;
    protected LinearLayout tabRow;
    protected ProgressBar progress;

    protected int userId;
    protected String selectedTab = "active";
    protected boolean loading;
    private boolean deletingConversation;
    private final java.util.HashSet<String> hiddenHistory = new java.util.HashSet<>();

    @Override
    protected void onCreate(
            Bundle savedInstanceState
    ) {
        super.onCreate(savedInstanceState);

        CustomerWindowPolicy.status(getWindow(), 
                Color.parseColor("#0B7CFF")
        );

        CustomerWindowPolicy.navigation(getWindow(), 
                Color.parseColor("#071426")
        );

        loadSession();
        setContentView(buildScreen());
        CustomerAppSettings.apply(this);

        CustomerChatNotificationPoller
                .requestPermission(this);

        CustomerChatNotificationPoller.start(
                this,
                userId
        );

        loadConversations();
    }

    @Override
    protected void onResume() {
        super.onResume();
        CustomerAppSettings.apply(this);

        if (!loading && listBox != null) {
            loadConversations();
        }
    }

    protected void loadSession() {
        try {
            SessionManager session =
                    new SessionManager(this);

            userId = Integer.parseInt(
                    first(
                            session.getId(),
                            session.getUserId(),
                            "0"
                    )
            );

        } catch (Exception ignored) {
            userId = 0;
        }
    }

    protected View buildScreen() {
        FrameLayout page =
                new FrameLayout(this);

        page.setBackgroundColor(
                Color.parseColor("#F4F7FB")
        );

        LinearLayout shell =
                new LinearLayout(this);

        shell.setOrientation(
                LinearLayout.VERTICAL
        );

        page.addView(
                shell,
                new FrameLayout.LayoutParams(
                        -1,
                        -1
                )
        );

        ScrollView scroll =
                new ScrollView(this);

        scroll.setFillViewport(true);
        scroll.setClipToPadding(false);

        pullRefresh = new CustomerPullRefreshLayout(this, scroll, () -> loadConversations(), () -> loading||deletingConversation||userId<=0);
        pullRefresh.setTimeoutAction(this::cancelConversations);
        shell.addView(
                pullRefresh,
                new LinearLayout.LayoutParams(
                        -1,
                        0,
                        1
                )
        );

        content =
                new LinearLayout(this);

        content.setOrientation(
                LinearLayout.VERTICAL
        );

        content.setPadding(
                dp(12),
                dp(10),
                dp(12),
                dp(12)
        );

        scroll.addView(
                content,
                new ScrollView.LayoutParams(
                        -1,
                        -2
                )
        );

        buildHeader();
        TextView pendingCenter = text("Pesan tertunda  ›", 11, "#1268D5", true);
        pendingCenter.setGravity(Gravity.CENTER_VERTICAL);
        pendingCenter.setPadding(dp(12), 0, dp(12), 0);
        pendingCenter.setBackground(roundStroke("#EDF5FF", "#D8E7F8", 12, 1));
        pendingCenter.setOnClickListener(v -> CustomerPendingMessageCenter.open(this));
        LinearLayout.LayoutParams pendingLp = new LinearLayout.LayoutParams(-1, dp(44));
        pendingLp.topMargin = dp(6);
        pendingLp.bottomMargin = dp(2);
        content.addView(pendingCenter, pendingLp);
        buildInfoCard();
        buildTabs();

        listBox =
                new LinearLayout(this);

        listBox.setOrientation(
                LinearLayout.VERTICAL
        );

        LinearLayout.LayoutParams listLp =
                new LinearLayout.LayoutParams(
                        -1,
                        -2
                );

        listLp.setMargins(
                0,
                dp(12),
                0,
                0
        );

        content.addView(
                listBox,
                listLp
        );

        shell.addView(
                buildBottomNavigation(),
                new LinearLayout.LayoutParams(
                        -1,
                        dp(CustomerCompactPremium.navHeight(this))
                )
        );

        progress =
                new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);

        progress.setVisibility(
                View.GONE
        );

        FrameLayout.LayoutParams progressLp =
                new FrameLayout.LayoutParams(
                        dp(44),
                        dp(44)
                );

        progressLp.gravity =
                Gravity.CENTER;

        page.addView(
                progress,
                progressLp
        );

        render();

        return page;
    }

    protected void buildHeader() {
        LinearLayout row =
                new LinearLayout(this);

        row.setGravity(
                Gravity.CENTER_VERTICAL
        );

        LinearLayout titleBox =
                new LinearLayout(this);

        titleBox.setOrientation(
                LinearLayout.VERTICAL
        );

        titleBox.addView(
                text(
                        "Pesan",
                        22,
                        "#142C48",
                        true
                )
        );

        titleBox.addView(
                text(
                        "Percakapan terkait pesanan Transiva",
                        11,
                        "#596C83",
                        false
                )
        );

        row.addView(
                titleBox,
                new LinearLayout.LayoutParams(
                        0,
                        -2,
                        1
                )
        );

        TextView refresh = text(
                "↻",
                22,
                "#0B7CFF",
                true
        );

        refresh.setGravity(
                Gravity.CENTER
        );

        refresh.setBackground(
                roundStroke(
                        "#FFFFFF",
                        "#DCE8F6",
                        12,
                        1
                )
        );

        refresh.setOnClickListener(
                view -> { if(pullRefresh!=null)pullRefresh.requestRefresh(); else loadConversations(); }
        );

        row.addView(
                refresh,
                new LinearLayout.LayoutParams(
                        dp(44),
                        dp(44)
                )
        );

        content.addView(row);
    }

    protected void buildInfoCard() {
        LinearLayout card =
                new LinearLayout(this);

        card.setOrientation(
                LinearLayout.HORIZONTAL
        );

        card.setGravity(
                Gravity.CENTER_VERTICAL
        );

        card.setPadding(
                dp(10),
                dp(7),
                dp(10),
                dp(7)
        );

        card.setBackground(
                gradient(
                        "#123F91",
                        "#186BC6",
                        12
                )
        );

        card.setElevation(0);

        ImageView icon =
                new ImageView(this);

        int resource =
                drawable("ic_nav_chat");

        if (resource != 0) {
            icon.setImageResource(
                    resource
            );
        }

        card.addView(
                icon,
                new LinearLayout.LayoutParams(
                        dp(30),
                        dp(30)
                )
        );

        LinearLayout info =
                new LinearLayout(this);

        info.setOrientation(
                LinearLayout.VERTICAL
        );

        info.setPadding(
                dp(11),
                0,
                0,
                0
        );

        info.addView(
                text(
                        "Chat aman dan terkait order",
                        13,
                        "#FFFFFF",
                        true
                )
        );

        info.addView(
                text(
                        "Terhubung langsung dengan mitra pesanan.",
                        10,
                        "#EAF5FF",
                        false
                )
        );

        card.addView(
                info,
                new LinearLayout.LayoutParams(
                        0,
                        -2,
                        1
                )
        );

        LinearLayout.LayoutParams cardLp =
                new LinearLayout.LayoutParams(
                        -1,
                        -2
                );

        cardLp.setMargins(
                0,
                dp(6),
                0,
                dp(6)
        );

        content.addView(
                card,
                cardLp
        );
    }

    protected void buildTabs() {
        tabRow =
                new LinearLayout(this);

        tabRow.setOrientation(
                LinearLayout.HORIZONTAL
        );

        tabRow.setPadding(
                dp(3),
                dp(3),
                dp(3),
                dp(3)
        );

        tabRow.setBackground(
                round("#EAF1FA", 12)
        );

        content.addView(
                tabRow,
                new LinearLayout.LayoutParams(
                        -1,
                        dp(CustomerCompactPremium.controlHeight(this))
                )
        );

        rebuildTabs();
    }



    protected void rebuildTabs() {
        tabRow.removeAllViews();

        Button active =
                tabButton(
                        "Aktif",
                        selectedTab.equals("active")
                );

        Button history =
                tabButton(
                        "Riwayat",
                        selectedTab.equals("history")
                );

        active.setOnClickListener(
                view -> {
                    selectedTab = "active";
                    rebuildTabs();
                    render();
                }
        );

        history.setOnClickListener(
                view -> {
                    selectedTab = "history";
                    rebuildTabs();
                    render();
                }
        );

        tabRow.addView(
                active,
                new LinearLayout.LayoutParams(
                        0,
                        -1,
                        1
                )
        );

        LinearLayout.LayoutParams historyLp =
                new LinearLayout.LayoutParams(
                        0,
                        -1,
                        1
                );

        historyLp.setMargins(
                dp(4),
                0,
                0,
                0
        );

        tabRow.addView(
                history,
                historyLp
        );
    }

    protected Button tabButton(
            String label,
            boolean selected
    ) {
        Button button =
                new Button(this);

        button.setText(label);
        button.setAllCaps(false);
        button.setMinHeight(0); button.setMinimumHeight(0); button.setPadding(dp(4),0,dp(4),0);
        button.setTextSize(12);

        button.setTextColor(
                Color.parseColor(
                        selected
                                ? "#FFFFFF"
                                : "#64748B"
                )
        );

        button.setTypeface(
                Typeface.DEFAULT,
                selected
                        ? Typeface.BOLD
                        : Typeface.NORMAL
        );

        button.setBackground(
                selected
                        ? gradient("#124CB1", "#1477D1", 9)
                        : round("#EAF1FA", 9)
        );

        if (selected) {
            button.setElevation(0);
        }

        return button;
    }

    private CustomerCancelableRead conversationRead;
    private long conversationGeneration;
    private void cancelConversations() {
        ++conversationGeneration; if(conversationRead!=null)conversationRead.cancel();conversationRead=null;
        loading=false;if(progress!=null)progress.setVisibility(View.GONE);render();
    }
    private void postConversations(CustomerCancelableRead request,long generation,Runnable result) {
        networkScope.post(mainHandler, () -> {
            if(isFinishing()||isDestroyed()||conversationRead!=request||generation!=conversationGeneration)return;
            if(!request.current()){cancelConversations();conversations.clear();render();if(pullRefresh!=null)pullRefresh.finish(false);return;}
            result.run();
        });
    }
    protected void loadConversations() {
        if(loading || deletingConversation)return;
        if(userId<=0){toast("Sesi pengguna tidak ditemukan");return;}
        CustomerSessionGuard session=CustomerSessionGuard.capture(this);
        if(!Integer.toString(userId).equals(session.account))return;
        loading=true;progress.setVisibility(pullRefresh!=null&&pullRefresh.isRefreshing()?View.GONE:View.VISIBLE);
        if(conversations.isEmpty())render();
        final long generation=++conversationGeneration;
        final CustomerCancelableRead request=new CustomerCancelableRead(this);conversationRead=request;
        request.start(() -> {
            try {
                JSONObject response=request.read(CONVERSATIONS_URL+"?chat_profiles=1&user_id="+userId+"&_="+System.currentTimeMillis(),null,20000);
                JSONArray array=response.optJSONArray("conversations");
                if(!response.optBoolean("success",false)||array==null)throw new IllegalStateException("Data belum dapat diperbarui");
                List<JSONObject> fresh=new ArrayList<>();for(int i=0;i<array.length();i++){JSONObject item=array.optJSONObject(i);if(item!=null)fresh.add(item);}
                postConversations(request,generation,() -> {
                    conversations.clear();conversations.addAll(fresh);loading=false;conversationRead=null;
                    progress.setVisibility(View.GONE);if(pullRefresh!=null)pullRefresh.finish(true);render();
                });
            } catch(Exception error) {postConversations(request,generation,() -> {
                loading=false;conversationRead=null;progress.setVisibility(View.GONE);
                boolean pulled=pullRefresh!=null&&pullRefresh.isRefreshing();if(pullRefresh!=null)pullRefresh.finish(false);
                render();if(!pulled)toast("Gagal memuat daftar pesan");
            });}
        }, () -> postConversations(request,generation,() -> {
            cancelConversations();if(pullRefresh!=null)pullRefresh.finish(false);
        }), () -> {if(!isFinishing()&&!isDestroyed()&&conversationRead==request&&conversationGeneration==generation){cancelConversations();if(pullRefresh!=null)pullRefresh.finish(false);}});
    }

    protected void render() {
        if (listBox == null) {
            return;
        }

        listBox.removeAllViews();

        if (loading && conversations.isEmpty()) {
            addState(
                    "Memuat percakapan...",
                    "Daftar pesan sedang diperbarui."
            );

            return;
        }

        List<JSONObject> filtered =
                new ArrayList<>();

        for (JSONObject item : conversations) {
            boolean history =
                    item.optBoolean(
                            "is_history",
                            false
                    )
                            || CustomerMessageStatus
                            .isEnded(
                                    item.optString(
                                            "status",
                                            ""
                                    )
                            );

            if (history && (!CustomerConversationHistoryPolicy.hasConversation(item)
                    || hiddenHistory.contains(conversationKey(item)))) continue;
            if (
                    selectedTab.equals("history")
                            == history
            ) {
                filtered.add(item);
            }
        }

        if (filtered.isEmpty()) {
            if (
                    selectedTab.equals(
                            "active"
                    )
            ) {
                addState(
                        "Belum ada pesan aktif",
                        "Percakapan akan tersedia setelah order diterima merchant atau driver."
                );

            } else {
                addState(
                        "Riwayat pesan masih kosong",
                        "Hanya percakapan yang pernah berisi pesan yang tampil di sini."
                );
            }

            return;
        }

        TextView title =
                text(
                        selectedTab.equals(
                                "active"
                        )
                                ? "Percakapan aktif"
                                : "Riwayat percakapan",
                        15,
                        "#142C48",
                        true
                );

        LinearLayout.LayoutParams titleLp =
                new LinearLayout.LayoutParams(
                        -1,
                        -2
                );

        titleLp.setMargins(
                0,
                0,
                0,
                dp(9)
        );

        listBox.addView(
                title,
                titleLp
        );

        if (selectedTab.equals("history")) {
            TextView hint = text("Tekan lama untuk menghapus percakapan", 10, "#71859A", false);
            hint.setPadding(dp(2), 0, dp(2), dp(9));
            listBox.addView(hint, new LinearLayout.LayoutParams(-1, -2));
        }
        for (JSONObject item : filtered) {
            listBox.addView(
                    conversationCard(item)
            );
        }
    }



    protected View conversationCard(
            JSONObject item
    ) {
        boolean history =
                item.optBoolean(
                        "is_history",
                        false
                )
                        || CustomerMessageStatus
                        .isEnded(
                                item.optString(
                                        "status",
                                        ""
                                )
                        );

        boolean canOpen =
                history
                        || item.optBoolean(
                        "chat_available",
                        false
                )
                        || CustomerMessageStatus
                        .canSend(
                                item.optString(
                                        "status",
                                        ""
                                )
                        );

        LinearLayout card =
                new LinearLayout(this);

        card.setOrientation(
                LinearLayout.HORIZONTAL
        );

        card.setGravity(
                Gravity.CENTER_VERTICAL
        );

        card.setPadding(
                dp(9),
                dp(9),
                dp(9),
                dp(9)
        );

        card.setBackground(
                roundStroke(
                        "#FFFFFF",
                        "#DFE7F1",
                        13,
                        1
                )
        );

        card.setElevation(0);

        FrameLayout iconFrame =
                new FrameLayout(this);

        iconFrame.setBackground(
                round(
                        serviceSoftColor(
                                item.optString(
                                        "order_type",
                                        ""
                                )
                        ),
                        14
                )
        );

        ImageView icon =
                new ImageView(this);

        int iconResource =
                serviceDrawable(
                        item.optString(
                                "order_type",
                                ""
                        )
                );

        if (iconResource != 0) {
            icon.setImageResource(
                    iconResource
            );
        }

        icon.setScaleType(
                ImageView.ScaleType
                        .CENTER_INSIDE
        );

        FrameLayout.LayoutParams iconLp =
                new FrameLayout.LayoutParams(
                        dp(28),
                        dp(28)
                );

        iconLp.gravity =
                Gravity.CENTER;

        iconFrame.addView(
                icon,
                iconLp
        );

        card.addView(
                iconFrame,
                new LinearLayout.LayoutParams(
                        dp(40),
                        dp(40)
                )
        );

        LinearLayout info =
                new LinearLayout(this);

        info.setOrientation(
                LinearLayout.VERTICAL
        );

        info.setPadding(
                dp(10),
                0,
                dp(7),
                0
        );

        String participant =
                first(
                        item.optString(
                                "participant_name"
                        ),
                        item.optString(
                                "driver"
                        ),
                        serviceName(
                                item.optString(
                                        "order_type",
                                        ""
                                )
                        )
                );

        String photoUrl = CallPeerIdentity.photoUrl(item.optString("participant_photo"));
        if (!photoUrl.isEmpty()) {
            CallVisuals.Avatar avatar = new CallVisuals.Avatar(this);
            avatar.name(participant);
            iconFrame.setBackground(null);
            iconFrame.removeView(icon);
            iconFrame.addView(avatar, new FrameLayout.LayoutParams(-1, -1));
            RemoteImageLoader.loadCenterCrop(avatar, photoUrl, 0);
        }

        TextView participantView =
                text(
                        participant,
                        14,
                        "#142C48",
                        true
                );

        participantView.setSingleLine(
                true
        );

        participantView.setEllipsize(
                TextUtils.TruncateAt.END
        );

        info.addView(
                participantView
        );

        info.addView(
                buildLastMessagePreview(
                        item,
                        participant,
                        history
                )
        );

        TextView orderInfo =
                text(
                        serviceName(
                                item.optString(
                                        "order_type",
                                        ""
                                )
                        )
                                + " • "
                                + CustomerMessageStatus
                                .orderLabel(
                                        item.optString(
                                                "status",
                                                ""
                                        ),
                                        item.optString(
                                                "order_type",
                                                ""
                                        )
                                ),
                        9,
                        history
                                ? "#657A91"
                                : "#0B7CFF",
                        true
                );

        orderInfo.setSingleLine(true);

        orderInfo.setEllipsize(
                TextUtils.TruncateAt.END
        );

        info.addView(orderInfo);

        card.addView(
                info,
                new LinearLayout.LayoutParams(
                        0,
                        -2,
                        1
                )
        );

        LinearLayout end =
                new LinearLayout(this);

        end.setOrientation(
                LinearLayout.VERTICAL
        );

        end.setGravity(Gravity.END);

        TextView date =
                text(
                        formatDate(
                                item.optString(
                                        "last_message_at",
                                        item.optString(
                                                "created_at",
                                                ""
                                        )
                                )
                        ),
                        9,
                        "#94A3B8",
                        false
                );

        date.setGravity(
                Gravity.END
        );

        end.addView(date);

        TextView arrow =
                text(
                        canOpen
                                ? "›"
                                : "🔒",
                        canOpen
                                ? 25
                                : 13,
                        canOpen
                                ? "#0B7CFF"
                                : "#94A3B8",
                        true
                );

        arrow.setGravity(
                Gravity.END
        );

        end.addView(arrow);

        card.addView(
                end,
                new LinearLayout.LayoutParams(
                        dp(53),
                        -2
                )
        );

        if (history) {
            card.setOnLongClickListener(view -> { confirmDeleteHistory(item); return true; });
            card.setContentDescription(participant + ". " + orderInfo.getText() + ". Riwayat percakapan. Tekan lama untuk menghapus dari daftar Anda.");
        }
        if (canOpen) {
            card.setOnClickListener(
                    view -> openRoom(
                            item,
                            history
                    )
            );

        } else {
            card.setOnClickListener(
                    view -> toast(
                            "Chat belum tersedia untuk status order ini."
                    )
            );
        }

        LinearLayout.LayoutParams cardLp =
                new LinearLayout.LayoutParams(
                        -1,
                        -2
                );

        cardLp.setMargins(
                0,
                0,
                0,
                dp(5)
        );

        card.setLayoutParams(
                cardLp
        );

        return card;
    }

    protected View buildLastMessagePreview(
            JSONObject item,
            String participant,
            boolean history
    ) {
        String fallback =
                CustomerMessageStatus
                        .availabilityLabel(
                                item.optString(
                                        "status",
                                        ""
                                ),
                                history
                        );

        String raw =
                item.optString(
                        "last_message",
                        ""
                ).trim();

        boolean imageMessage =
                isImageMessage(raw);

        String preview;

        if (imageMessage) {
            preview =
                    isLastMessageMine(item)
                            ? "Anda mengirim foto"
                            : first(
                            participant,
                            "Mitra"
                    )
                            + " mengirim foto";

        } else {
            preview = first(
                    raw,
                    fallback,
                    "Belum ada pesan"
            );
        }

        LinearLayout row =
                new LinearLayout(this);

        row.setOrientation(
                LinearLayout.HORIZONTAL
        );

        row.setGravity(
                Gravity.CENTER_VERTICAL
        );

        if (imageMessage) {
            row.setPadding(
                    dp(5),
                    dp(2),
                    dp(5),
                    dp(2)
            );

            row.setBackground(
                    round(
                            history
                                    ? "#F1F5F9"
                                    : "#EAF4FF",
                            9
                    )
            );

            TextView camera =
                    text(
                            "▣",
                            11,
                            history
                                    ? "#64748B"
                                    : "#0B7CFF",
                            true
                    );

            camera.setGravity(
                    Gravity.CENTER
            );

            LinearLayout.LayoutParams cameraLp =
                    new LinearLayout.LayoutParams(
                            dp(20),
                            dp(20)
                    );

            cameraLp.setMargins(
                    0,
                    0,
                    dp(4),
                    0
            );

            row.addView(
                    camera,
                    cameraLp
            );
        }

        TextView message =
                text(
                        preview,
                        11,
                        imageMessage
                                ? (
                                history
                                        ? "#64748B"
                                        : "#0B5FAF"
                        )
                                : "#64748B",
                        imageMessage
                );

        message.setSingleLine(true);

        message.setEllipsize(
                TextUtils.TruncateAt.END
        );

        message.setMaxLines(1);

        row.addView(
                message,
                new LinearLayout.LayoutParams(
                        0,
                        -2,
                        1
                )
        );

        LinearLayout.LayoutParams rowLp =
                new LinearLayout.LayoutParams(
                        -1,
                        -2
                );

        rowLp.setMargins(
                0,
                dp(2),
                0,
                dp(2)
        );

        row.setLayoutParams(rowLp);

        return row;
    }

    protected boolean isImageMessage(
            String message
    ) {
        String value =
                message == null
                        ? ""
                        : message.trim();

        return value.startsWith(
                IMAGE_PREFIX
        )
                || value.startsWith(
                IMAGE_V2_PREFIX
        );
    }



    protected boolean isLastMessageMine(
            JSONObject item
    ) {
        if (
                item.optBoolean(
                        "last_message_is_mine",
                        false
                )
                        || item.optBoolean(
                        "is_mine",
                        false
                )
        ) {
            return true;
        }

        String sender =
                first(
                        item.optString(
                                "last_sender_type"
                        ),
                        item.optString(
                                "sender_type"
                        ),
                        item.optString(
                                "last_message_sender"
                        ),
                        item.optString(
                                "sender_role"
                        )
                ).toLowerCase(
                        Locale.US
                );

        return sender.equals(
                "customer"
        )
                || sender.equals(
                "user"
        )
                || sender.equals(
                "pelanggan"
        );
    }

    private String conversationKey(JSONObject item) {
        return item.optString("source", "orders") + ":"
                + first(item.optString("order_db_id"), item.optString("id"));
    }

    private void confirmDeleteHistory(JSONObject item) {
        if (deletingConversation) { toast("Sedang menghapus riwayat…"); return; }
        if (!item.optBoolean("is_history", false) && !CustomerMessageStatus.isEnded(item.optString("status"))) return;
        final CustomerTransportSession owner = CustomerTransportSession.capture(this);
        new TransivaAlertDialogBuilder(this)
                .setTitle("Hapus riwayat percakapan?")
                .setMessage("Percakapan ini akan dihapus dari daftar pesan akun Anda. Data pesanan dan riwayat driver tetap tersimpan.")
                .setNegativeButton("Kembali", null)
                .setPositiveButton("Hapus", (dialog, which) -> {
                    if (deletingConversation || !owner.matches(this)) return;
                    deleteHistory(item, owner);
                }).show();
    }

    private void deleteHistory(JSONObject item, CustomerTransportSession owner) {
        final String key = conversationKey(item);
        final JSONObject payload = new JSONObject();
        try {
            payload.put("source", item.optString("source", "orders"));
            payload.put("order_db_id", first(item.optString("order_db_id"), item.optString("id")));
        } catch (Exception error) { toast("Identitas percakapan tidak valid"); return; }
        // Invalidate the in-flight list before mutation, so an older GET cannot restore the row.
        cancelConversations();
        if (pullRefresh != null) pullRefresh.finish(false);
        deletingConversation = true;
        progress.setVisibility(View.VISIBLE);
        networkScope.execute(() -> {
            try {
                JSONObject response = TransivaHttpRepository.postJson(this,
                        BASE_URL + "server/hide_customer_conversation.php", payload, 20000, owner);
                final boolean success = response.optBoolean("success", false);
                final String message = response.optString("message", success
                        ? "Percakapan dihapus dari riwayat Anda." : "Riwayat belum dapat dihapus. Coba lagi.");
                networkScope.post(mainHandler, () -> {
                    deletingConversation = false;
                    if (isFinishing() || isDestroyed() || !owner.matches(this)) return;
                    progress.setVisibility(View.GONE);
                    if (success) {
                        hiddenHistory.add(key);
                        for (int i = conversations.size() - 1; i >= 0; i--)
                            if (key.equals(conversationKey(conversations.get(i)))) conversations.remove(i);
                    }
                    render(); toast(message);
                    if (success) loadConversations();
                });
            } catch (Exception error) {
                networkScope.post(mainHandler, () -> {
                    deletingConversation = false;
                    if (isFinishing() || isDestroyed() || !owner.matches(this)) return;
                    progress.setVisibility(View.GONE);
                    toast("Riwayat belum terkonfirmasi dihapus. Muat ulang untuk memeriksa, lalu coba lagi bila masih tampil.");
                    render(); loadConversations();
                });
            }
        }, () -> networkScope.post(mainHandler, () -> {
            deletingConversation = false;
            if (isFinishing() || isDestroyed() || !owner.matches(this)) return;
            progress.setVisibility(View.GONE); toast("Penghapusan belum dimulai. Coba lagi.");
        }));
    }

    protected void openRoom(
            JSONObject item,
            boolean history
    ) {
        Intent intent =
                new Intent(
                        this,
                        CustomerChatRoomActivity.class
                );

        intent.putExtra(
                "order_id",
                first(
                        item.optString(
                                "order_id"
                        ),
                        item.optString(
                                "id"
                        )
                )
        );

        intent.putExtra(
                "room_id",
                item.optString(
                        "room_id",
                        ""
                )
        );

        intent.putExtra("order_db_id", first(item.optString("order_db_id"), item.optString("id")));
        intent.putExtra("order_source", item.optString("source", "orders"));
        intent.putExtra("participant_photo", item.optString("participant_photo"));

        intent.putExtra(
                "driver_name",
                item.optString(
                        "driver",
                        ""
                )
        );

        intent.putExtra(
                "participant_name",
                item.optString(
                        "participant_name",
                        ""
                )
        );

        intent.putExtra(
                "order_type",
                item.optString(
                        "order_type",
                        ""
                )
        );

        intent.putExtra(
                "order_status",
                item.optString(
                        "status",
                        ""
                )
        );

        intent.putExtra(
                "read_only",
                history
        );

        startActivity(intent);
    }

    protected void addState(
            String title,
            String description
    ) {
        LinearLayout card =
                new LinearLayout(this);

        card.setOrientation(
                LinearLayout.VERTICAL
        );

        card.setGravity(
                Gravity.CENTER
        );

        card.setPadding(
                dp(13),
                dp(16),
                dp(13),
                dp(16)
        );

        card.setBackground(
                roundStroke(
                        "#FFFFFF",
                        "#DFE7F1",
                        14,
                        1
                )
        );

        ImageView image =
                new ImageView(this);

        int resource =
                drawable("ic_nav_chat");

        if (resource != 0) {
            image.setImageResource(
                    resource
            );
        }

        image.setAlpha(0.7f);

        card.addView(
                image,
                new LinearLayout.LayoutParams(
                        dp(40),
                        dp(40)
                )
        );

        TextView heading =
                text(
                        title,
                        14,
                        "#142C48",
                        true
                );

        heading.setGravity(
                Gravity.CENTER
        );

        LinearLayout.LayoutParams headingLp =
                new LinearLayout.LayoutParams(
                        -1,
                        -2
                );

        headingLp.setMargins(
                0,
                dp(6),
                0,
                dp(5)
        );

        card.addView(
                heading,
                headingLp
        );

        TextView body =
                text(
                        description,
                        11,
                        "#596C83",
                        false
                );

        body.setGravity(
                Gravity.CENTER
        );

        card.addView(body);
        listBox.addView(card);
    }

    protected View buildBottomNavigation() {
        return CustomerBottomNavigation.build(this, CustomerPageTransition.CHAT);
    }

    protected void openTransactions() {
        String[] candidates = {
                "com.transiva.app.CustomerBalanceHistoryActivity",
                "com.transiva.app.BalanceTransactionHistoryActivity",
                "com.transiva.app.CustomerTransactionHistoryActivity",
                "com.transiva.app.CustomerTopUpActivity"
        };

        for (String className : candidates) {
            try {
                startActivity(
                        new Intent(
                                this,
                                Class.forName(
                                        className
                                )
                        )
                );

                return;

            } catch (Exception ignored) {
            }
        }

        toast(
                "Halaman transaksi sedang disiapkan"
        );
    }

    protected String serviceName(
            String type
    ) {
        type =
                CustomerMessageStatus
                        .normalize(type);

        if (type.contains("food")) {
            return "TransFood";
        }

        if (
                type.contains("car")
                        || type.contains("mobil")
        ) {
            return "TransCar";
        }

        if (type.contains("tour")) {
            return "TransTour";
        }

        if (type.contains("laundry")) {
            return "Laundry";
        }

        if (type.contains("simpel")) return "Trans Simpel";
        if (type.contains("pickup")) {
            return "TransSend";
        }

        if (type.contains("mart")) {
            return "TransShop";
        }

        return "TransRide";
    }

    protected int serviceDrawable(
            String type
    ) {
        type =
                CustomerMessageStatus
                        .normalize(type);

        if (type.contains("food")) {
            return drawable(
                    "ic_service_food"
            );
        }

        if (
                type.contains("car")
                        || type.contains("mobil")
        ) {
            return drawable(
                    "ic_service_car"
            );
        }

        if (type.contains("tour")) {
            return drawable(
                    "ic_service_tour"
            );
        }

        if (type.contains("laundry")) {
            return drawable(
                    "ic_service_laundry"
            );
        }

        if (type.contains("pickup") || type.contains("simpel")) {
            return drawable(
                    "ic_service_pickup"
            );
        }

        if (type.contains("mart")) {
            return drawable(
                    "ic_service_mart"
            );
        }

        return drawable(
                "ic_service_ride"
        );
    }

    protected String serviceSoftColor(
            String type
    ) {
        type =
                CustomerMessageStatus
                        .normalize(type);

        if (type.contains("food")) {
            return "#FFF4E8";
        }

        if (type.contains("tour")) {
            return "#F2EDFF";
        }

        if (type.contains("laundry")) {
            return "#ECFDF5";
        }

        return "#EAF4FF";
    }

    protected String formatDate(
            String value
    ) {
        if (
                value == null
                        || value.trim().isEmpty()
        ) {
            return "";
        }

        String[] formats = {
                "yyyy-MM-dd HH:mm:ss",
                "yyyy-MM-dd'T'HH:mm:ss"
        };

        for (String format : formats) {
            try {
                Date date =
                        new SimpleDateFormat(
                                format,
                                Locale.US
                        ).parse(
                                value.trim()
                        );

                if (date != null) {
                    return new SimpleDateFormat(
                            "dd MMM\nHH:mm",
                            new Locale(
                                    "id",
                                    "ID"
                            )
                    ).format(date);
                }

            } catch (Exception ignored) {
            }
        }

        return value;
    }

    protected TextView text(
            String value,
            int size,
            String color,
            boolean bold
    ) {
        TextView view =
                new TextView(this);

        view.setText(
                value == null
                        ? ""
                        : value
        );

        view.setTextSize(size);

        view.setTextColor(
                Color.parseColor(color)
        );

        view.setIncludeFontPadding(
                false
        );

        if (bold) {
            view.setTypeface(
                    Typeface.DEFAULT,
                    Typeface.BOLD
            );
        }

        return view;
    }

    protected GradientDrawable round(
            String color,
            int radius
    ) {
        GradientDrawable drawable =
                new GradientDrawable();

        drawable.setColor(
                Color.parseColor(color)
        );

        drawable.setCornerRadius(
                dp(radius)
        );

        return drawable;
    }

    protected GradientDrawable roundStroke(
            String fill,
            String stroke,
            int radius,
            int width
    ) {
        GradientDrawable drawable =
                round(
                        fill,
                        radius
                );

        drawable.setStroke(
                dp(width),
                Color.parseColor(stroke)
        );

        return drawable;
    }



    private GradientDrawable gradient(
            String start,
            String end,
            int radius
    ) {
        GradientDrawable drawable =
                new GradientDrawable(
                        GradientDrawable
                                .Orientation
                                .LEFT_RIGHT,
                        new int[]{
                                Color.parseColor(start),
                                Color.parseColor(end)
                        }
                );

        drawable.setCornerRadius(
                dp(radius)
        );

        return drawable;
    }

    private int drawable(
            String name
    ) {
        return getResources()
                .getIdentifier(
                        name,
                        "drawable",
                        getPackageName()
                );
    }

    private int dp(int value) {
        return Math.round(
                value
                        * getResources()
                        .getDisplayMetrics()
                        .density
        );
    }

    private String first(
            String... values
    ) {
        if (values == null) {
            return "";
        }

        for (String value : values) {
            if (
                    value != null
                            && !value.trim()
                            .isEmpty()
                            && !"null"
                            .equalsIgnoreCase(
                                    value.trim()
                            )
                            && !"undefined"
                            .equalsIgnoreCase(
                                    value.trim()
                            )
            ) {
                return value.trim();
            }
        }

        return "";
    }

    private void toast(
            String message
    ) {
        Toast.makeText(
                this,
                message,
                Toast.LENGTH_SHORT
        ).show();
    }

    @Override
    protected void onDestroy() {
        cancelConversations();
        networkScope.destroy();
        super.onDestroy();
    }

}
