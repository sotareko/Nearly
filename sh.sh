#!/bin/sh
# Nearly: чёрно-фиолетовое меню, новая кнопка создания, крутой огонёк + пуш в GitHub
# Запуск из корня проекта:  sh violet_menu.sh

GH_USER="sotareko"
GH_REPO="Nearly"
GH_TOKEN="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"

cd "$(dirname "$0")" 2>/dev/null
if [ ! -f app/src/main/res/layout/activity_main.xml ]; then
  echo "Не найден app/src/main/res/layout/activity_main.xml"
  echo "Положи скрипт в корень проекта и запусти снова."
  exit 1
fi

RES=app/src/main/res
SRC=app/src/main/java/com/melnikgames/rave

# ---------- цвета ----------
cat > $RES/values/colors_menu.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <color name="nm_bg">#FF08060F</color>
    <color name="nm_surface">#FF130F20</color>
    <color name="nm_surface2">#FF1D1733</color>
    <color name="nm_stroke">#FF2D2450</color>
    <color name="nm_text_dim">#FF9A93B8</color>
    <color name="nm_accent">#FFA78BFA</color>
    <color name="nm_accent_soft">#33A78BFA</color>
    <color name="nm_on_accent">#FFFFFFFF</color>
    <color name="nm_on_accent_dim">#BFFFFFFF</color>
    <color name="nm_graphite">#FF2A2E36</color>
    <color name="sd_surface">#FF120D22</color>
    <color name="sd_surface2">#FF1D1733</color>
    <color name="sd_on_surface">#FFF1ECFF</color>
    <color name="sd_on_variant">#FFB4ACD6</color>
    <color name="sd_primary">#FFB794F6</color>
</resources>
EOF

# ---------- стиль диалогов огоньков ----------
cat > $RES/values/styles_streak.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<resources>
    <style name="ShapeAppearance.Nearly.StreakDialog" parent="ShapeAppearance.Material3.LargeComponent">
        <item name="cornerFamily">rounded</item>
        <item name="cornerSize">28dp</item>
    </style>
    <style name="ThemeOverlay.Nearly.StreakDialog" parent="ThemeOverlay.Material3.MaterialAlertDialog">
        <item name="colorSurface">@color/sd_surface</item>
        <item name="colorSurfaceVariant">@color/sd_surface2</item>
        <item name="colorOnSurface">@color/sd_on_surface</item>
        <item name="colorOnSurfaceVariant">@color/sd_on_variant</item>
        <item name="colorPrimary">@color/sd_primary</item>
        <item name="shapeAppearanceLargeComponent">@style/ShapeAppearance.Nearly.StreakDialog</item>
    </style>
</resources>
EOF

# ---------- drawable ----------
cat > $RES/drawable/nm_bg.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="@color/nm_bg" />
</shape>
EOF

cat > $RES/drawable/nm_card_create.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<layer-list xmlns:android="http://schemas.android.com/apk/res/android">
    <item>
        <shape android:shape="rectangle">
            <gradient
                android:angle="315"
                android:centerColor="#FF6D3AE0"
                android:endColor="#FF2E1065"
                android:startColor="#FF9F6BFF" />
            <corners android:radius="28dp" />
        </shape>
    </item>
    <item>
        <shape android:shape="rectangle">
            <gradient
                android:centerX="0.9"
                android:centerY="0.1"
                android:endColor="#00FFFFFF"
                android:gradientRadius="240dp"
                android:startColor="#59FFFFFF"
                android:type="radial" />
            <corners android:radius="28dp" />
        </shape>
    </item>
</layer-list>
EOF

cat > $RES/drawable/nm_ring.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="oval">
    <solid android:color="#00000000" />
    <stroke android:width="1dp" android:color="#26FFFFFF" />
</shape>
EOF

cat > $RES/drawable/nm_icon_glass.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="oval">
    <solid android:color="#33FFFFFF" />
    <stroke android:width="1dp" android:color="#40FFFFFF" />
</shape>
EOF

cat > $RES/drawable/nm_arrow_btn.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="oval">
    <solid android:color="#FFFFFFFF" />
</shape>
EOF

cat > $RES/drawable/nm_card_join.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="@color/nm_surface" />
    <corners android:radius="24dp" />
</shape>
EOF

cat > $RES/drawable/nm_chip.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="@color/nm_surface2" />
    <corners android:radius="12dp" />
</shape>
EOF

cat > $RES/drawable/nm_badge.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="oval">
    <solid android:color="@color/nm_accent" />
</shape>
EOF

cat > $RES/drawable/nm_avatar_ring.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="oval">
    <solid android:color="#00000000" />
    <stroke android:width="2dp" android:color="@color/nm_accent" />
</shape>
EOF

cat > $RES/drawable/nm_icon_dark.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="oval">
    <solid android:color="#26000000" />
</shape>
EOF

cat > $RES/drawable/nm_icon_soft.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="oval">
    <solid android:color="@color/nm_accent_soft" />
</shape>
EOF

cat > $RES/drawable/nm_circle.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="oval">
    <solid android:color="@color/nm_surface2" />
</shape>
EOF

cat > $RES/drawable/nm_thumb.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<shape xmlns:android="http://schemas.android.com/apk/res/android" android:shape="rectangle">
    <solid android:color="@color/nm_surface2" />
    <corners android:radius="14dp" />
</shape>
EOF

# ---------- главное меню ----------
cat > $RES/layout/activity_main.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<FrameLayout xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:app="http://schemas.android.com/apk/res-auto"
    android:layout_width="match_parent"
    android:layout_height="match_parent"
    android:background="@drawable/nm_bg">

    <View
        android:id="@+id/glowTop"
        android:layout_width="320dp"
        android:layout_height="320dp"
        android:layout_gravity="top|end"
        android:visibility="gone" />

    <View
        android:id="@+id/glowBottom"
        android:layout_width="300dp"
        android:layout_height="300dp"
        android:layout_gravity="bottom|start"
        android:visibility="gone" />

    <com.melnikgames.rave.ParticlesView
        android:id="@+id/particles"
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        android:importantForAccessibility="no"
        android:visibility="gone" />

    <com.melnikgames.rave.SpringScrollView
        android:id="@+id/scroll"
        android:layout_width="match_parent"
        android:layout_height="match_parent"
        android:fillViewport="true"
        android:overScrollMode="never">

        <LinearLayout
            android:layout_width="match_parent"
            android:layout_height="wrap_content"
            android:orientation="vertical"
            android:paddingStart="20dp"
            android:paddingTop="14dp"
            android:paddingEnd="20dp"
            android:paddingBottom="32dp">

            <!-- Верхняя панель: аватар, приветствие, действия -->
            <LinearLayout
                android:id="@+id/headerRow"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:gravity="center_vertical"
                android:orientation="horizontal">

                <FrameLayout
                    android:id="@+id/layoutProfile"
                    android:layout_width="52dp"
                    android:layout_height="52dp"
                    android:background="?attr/selectableItemBackgroundBorderless"
                    android:clickable="true"
                    android:contentDescription="@string/profile_title"
                    android:focusable="true">

                    <ImageView
                        android:id="@+id/imgAvatar"
                        android:layout_width="52dp"
                        android:layout_height="52dp"
                        android:layout_gravity="center"
                        android:background="@drawable/nm_avatar_ring"
                        android:importantForAccessibility="no"
                        android:padding="3dp"
                        android:scaleType="centerCrop" />
                </FrameLayout>

                <LinearLayout
                    android:layout_width="0dp"
                    android:layout_height="wrap_content"
                    android:layout_marginStart="14dp"
                    android:layout_weight="1"
                    android:orientation="vertical">

                    <TextView
                        android:id="@+id/txtGreeting"
                        style="@style/TextBody"
                        android:layout_width="wrap_content"
                        android:layout_height="wrap_content"
                        android:textColor="@color/nm_text_dim"
                        android:textSize="13sp" />

                    <TextView
                        android:id="@+id/txtUserName"
                        android:layout_width="wrap_content"
                        android:layout_height="wrap_content"
                        android:layout_marginTop="1dp"
                        android:ellipsize="end"
                        android:maxLines="1"
                        android:textColor="@color/white"
                        android:textSize="20sp"
                        android:textStyle="bold" />
                </LinearLayout>

                <FrameLayout
                    android:id="@+id/frameReports"
                    android:layout_width="40dp"
                    android:layout_height="40dp"
                    android:layout_marginStart="8dp"
                    android:visibility="gone">

                    <com.google.android.material.card.MaterialCardView
                        android:id="@+id/cardReports"
                        android:layout_width="40dp"
                        android:layout_height="40dp"
                        android:clickable="true"
                        android:contentDescription="Жалобы"
                        android:focusable="true"
                        app:cardBackgroundColor="@color/nm_surface"
                        app:cardCornerRadius="20dp"
                        app:cardElevation="0dp"
                        app:strokeColor="@color/nm_stroke"
                        app:strokeWidth="1dp">

                        <ImageView
                            android:layout_width="20dp"
                            android:layout_height="20dp"
                            android:layout_gravity="center"
                            android:importantForAccessibility="no"
                            android:scaleType="fitCenter"
                            android:src="@drawable/ic_report"
                            android:tint="#FFFFB74D" />
                    </com.google.android.material.card.MaterialCardView>

                    <TextView
                        android:id="@+id/txtReportsBadge"
                        android:layout_width="wrap_content"
                        android:layout_height="18dp"
                        android:layout_gravity="top|end"
                        android:background="@drawable/nm_badge"
                        android:gravity="center"
                        android:minWidth="18dp"
                        android:paddingStart="4dp"
                        android:paddingEnd="4dp"
                        android:textColor="@color/nm_on_accent"
                        android:textSize="10sp"
                        android:textStyle="bold"
                        android:visibility="gone" />
                </FrameLayout>

                <com.google.android.material.card.MaterialCardView
                    android:id="@+id/cardOnline"
                    android:layout_width="wrap_content"
                    android:layout_height="40dp"
                    android:layout_marginStart="8dp"
                    android:clickable="true"
                    android:contentDescription="Сейчас онлайн в комнатах"
                    android:focusable="true"
                    app:cardBackgroundColor="@color/nm_surface"
                    app:cardCornerRadius="20dp"
                    app:cardElevation="0dp"
                    app:strokeColor="@color/nm_stroke"
                    app:strokeWidth="1dp">

                    <LinearLayout
                        android:layout_width="wrap_content"
                        android:layout_height="match_parent"
                        android:gravity="center_vertical"
                        android:orientation="horizontal"
                        android:paddingStart="14dp"
                        android:paddingEnd="14dp">

                        <View
                            android:layout_width="8dp"
                            android:layout_height="8dp"
                            android:background="@drawable/bg_online_dot"
                            android:importantForAccessibility="no" />

                        <TextView
                            android:id="@+id/txtOnlineTotal"
                            android:layout_width="wrap_content"
                            android:layout_height="wrap_content"
                            android:layout_marginStart="8dp"
                            android:maxLines="1"
                            android:text="–"
                            android:textColor="@color/white"
                            android:textSize="14sp"
                            android:textStyle="bold" />
                    </LinearLayout>
                </com.google.android.material.card.MaterialCardView>

                <FrameLayout
                    android:layout_width="40dp"
                    android:layout_height="40dp"
                    android:layout_marginStart="8dp">

                    <com.google.android.material.card.MaterialCardView
                        android:id="@+id/tutorialCard"
                        android:layout_width="40dp"
                        android:layout_height="40dp"
                        android:clickable="true"
                        android:contentDescription="@string/tutorial_card_title"
                        android:focusable="true"
                        app:cardBackgroundColor="@color/nm_surface"
                        app:cardCornerRadius="20dp"
                        app:cardElevation="0dp"
                        app:strokeColor="@color/nm_stroke"
                        app:strokeWidth="1dp">

                        <TextView
                            android:id="@+id/tutorialIcon"
                            android:layout_width="wrap_content"
                            android:layout_height="wrap_content"
                            android:layout_gravity="center"
                            android:importantForAccessibility="no"
                            android:text="?"
                            android:textColor="@color/white"
                            android:textSize="18sp"
                            android:textStyle="bold" />
                    </com.google.android.material.card.MaterialCardView>

                    <TextView
                        android:id="@+id/tutorialBadge"
                        android:layout_width="10dp"
                        android:layout_height="10dp"
                        android:layout_gravity="top|end"
                        android:layout_margin="2dp"
                        android:background="@drawable/nm_badge"
                        android:importantForAccessibility="no"
                        android:visibility="gone" />
                </FrameLayout>
            </LinearLayout>

            <!-- Название и слоган -->
            <LinearLayout
                android:id="@+id/blockHero"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="28dp"
                android:orientation="vertical">

                <TextView
                    android:id="@+id/txtNearlyTitle"
                    android:layout_width="wrap_content"
                    android:layout_height="wrap_content"
                    android:letterSpacing="-0.02"
                    android:text="@string/app_name"
                    android:textColor="@color/white"
                    android:textSize="38sp"
                    android:textStyle="bold" />

                <TextView
                    android:id="@+id/txtTagline"
                    style="@style/TextBody"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:layout_marginTop="4dp"
                    android:text="@string/tagline"
                    android:textColor="@color/nm_text_dim"
                    android:textSize="14sp" />
            </LinearLayout>

            <!-- Главная кнопка: широкая плитка -->
            <com.google.android.material.card.MaterialCardView
                android:id="@+id/cardCreate"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="20dp"
                android:clickable="true"
                android:focusable="true"
                app:cardBackgroundColor="@android:color/transparent"
                app:cardCornerRadius="28dp"
                app:cardElevation="0dp"
                app:strokeWidth="0dp">

                <FrameLayout
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:background="@drawable/nm_card_create"
                    android:minHeight="188dp">

                    <View
                        android:layout_width="260dp"
                        android:layout_height="260dp"
                        android:layout_gravity="top|end"
                        android:layout_marginTop="-100dp"
                        android:layout_marginEnd="-90dp"
                        android:background="@drawable/nm_ring"
                        android:importantForAccessibility="no" />

                    <View
                        android:layout_width="170dp"
                        android:layout_height="170dp"
                        android:layout_gravity="top|end"
                        android:layout_marginTop="-55dp"
                        android:layout_marginEnd="-50dp"
                        android:background="@drawable/nm_ring"
                        android:importantForAccessibility="no" />

                    <LinearLayout
                        android:layout_width="match_parent"
                        android:layout_height="match_parent"
                        android:gravity="bottom"
                        android:orientation="vertical"
                        android:padding="22dp">

                        <FrameLayout
                            android:layout_width="52dp"
                            android:layout_height="52dp"
                            android:background="@drawable/nm_icon_glass">

                            <ImageView
                                android:layout_width="26dp"
                                android:layout_height="26dp"
                                android:layout_gravity="center"
                                android:importantForAccessibility="no"
                                android:src="@drawable/ic_add"
                                android:tint="@color/white" />
                        </FrameLayout>

                        <TextView
                            android:layout_width="wrap_content"
                            android:layout_height="wrap_content"
                            android:layout_marginTop="28dp"
                            android:layout_marginEnd="76dp"
                            android:text="@string/create_room"
                            android:textColor="@color/white"
                            android:textSize="24sp"
                            android:textStyle="bold" />

                        <TextView
                            android:layout_width="wrap_content"
                            android:layout_height="wrap_content"
                            android:layout_marginTop="4dp"
                            android:layout_marginEnd="76dp"
                            android:text="@string/create_room_sub"
                            android:textColor="@color/nm_on_accent_dim"
                            android:textSize="13sp" />
                    </LinearLayout>

                    <FrameLayout
                        android:layout_width="52dp"
                        android:layout_height="52dp"
                        android:layout_gravity="bottom|end"
                        android:layout_margin="22dp"
                        android:background="@drawable/nm_arrow_btn">

                        <ImageView
                            android:layout_width="24dp"
                            android:layout_height="24dp"
                            android:layout_gravity="center"
                            android:importantForAccessibility="no"
                            android:src="@drawable/ic_chevron_right"
                            android:tint="#FF4C1D95" />
                    </FrameLayout>
                </FrameLayout>
            </com.google.android.material.card.MaterialCardView>

            <!-- Вторая кнопка: строка со стрелкой -->
            <com.google.android.material.card.MaterialCardView
                android:id="@+id/cardJoin"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="12dp"
                android:clickable="true"
                android:focusable="true"
                app:cardBackgroundColor="@android:color/transparent"
                app:cardCornerRadius="24dp"
                app:cardElevation="0dp"
                app:strokeColor="@color/nm_stroke"
                app:strokeWidth="1dp">

                <FrameLayout
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:background="@drawable/nm_card_join">

                    <LinearLayout
                        android:layout_width="match_parent"
                        android:layout_height="wrap_content"
                        android:gravity="center_vertical"
                        android:orientation="horizontal"
                        android:padding="16dp">

                        <FrameLayout
                            android:layout_width="48dp"
                            android:layout_height="48dp"
                            android:background="@drawable/nm_icon_soft">

                            <ImageView
                                android:layout_width="24dp"
                                android:layout_height="24dp"
                                android:layout_gravity="center"
                                android:importantForAccessibility="no"
                                android:src="@drawable/ic_group"
                                android:tint="@color/nm_accent" />
                        </FrameLayout>

                        <LinearLayout
                            android:layout_width="0dp"
                            android:layout_height="wrap_content"
                            android:layout_marginStart="14dp"
                            android:layout_weight="1"
                            android:orientation="vertical">

                            <TextView
                                android:layout_width="match_parent"
                                android:layout_height="wrap_content"
                                android:text="@string/join_room"
                                android:textColor="@color/white"
                                android:textSize="16sp"
                                android:textStyle="bold" />

                            <TextView
                                android:layout_width="match_parent"
                                android:layout_height="wrap_content"
                                android:layout_marginTop="2dp"
                                android:text="@string/join_room_sub"
                                android:textColor="@color/nm_text_dim"
                                android:textSize="12sp" />
                        </LinearLayout>

                        <ImageView
                            android:layout_width="22dp"
                            android:layout_height="22dp"
                            android:importantForAccessibility="no"
                            android:src="@drawable/ic_chevron_right"
                            android:tint="@color/nm_text_dim" />
                    </LinearLayout>
                </FrameLayout>
            </com.google.android.material.card.MaterialCardView>

            <!-- Статистика -->
            <LinearLayout
                android:layout_width="match_parent"
                android:layout_height="116dp"
                android:layout_marginTop="12dp"
                android:orientation="horizontal">

                <com.google.android.material.card.MaterialCardView
                    android:id="@+id/cardStatTime"
                    android:layout_width="0dp"
                    android:layout_height="match_parent"
                    android:layout_marginEnd="6dp"
                    android:layout_weight="1"
                    android:clickable="true"
                    android:focusable="true"
                    app:cardBackgroundColor="@color/nm_surface"
                    app:cardCornerRadius="22dp"
                    app:cardElevation="0dp"
                    app:strokeColor="@color/nm_stroke"
                    app:strokeWidth="1dp">

                    <LinearLayout
                        android:layout_width="match_parent"
                        android:layout_height="match_parent"
                        android:orientation="vertical"
                        android:padding="16dp">

                        <FrameLayout
                            android:id="@+id/iconClock"
                            android:layout_width="24dp"
                            android:layout_height="24dp">

                            <ImageView
                                android:layout_width="match_parent"
                                android:layout_height="match_parent"
                                android:importantForAccessibility="no"
                                android:src="@drawable/ic_clock_face"
                                android:tint="@color/nm_accent" />

                            <ImageView
                                android:id="@+id/clockHourHand"
                                android:layout_width="match_parent"
                                android:layout_height="match_parent"
                                android:importantForAccessibility="no"
                                android:src="@drawable/ic_clock_hand_hour"
                                android:tint="@color/nm_accent" />

                            <ImageView
                                android:id="@+id/clockMinHand"
                                android:layout_width="match_parent"
                                android:layout_height="match_parent"
                                android:importantForAccessibility="no"
                                android:src="@drawable/ic_clock_hand_min"
                                android:tint="@color/nm_accent" />
                        </FrameLayout>

                        <View
                            android:layout_width="match_parent"
                            android:layout_height="0dp"
                            android:layout_weight="1"
                            android:importantForAccessibility="no" />

                        <TextView
                            android:id="@+id/txtStatTime"
                            android:layout_width="match_parent"
                            android:layout_height="wrap_content"
                            android:ellipsize="end"
                            android:maxLines="1"
                            android:textColor="@color/white"
                            android:textSize="20sp"
                            android:textStyle="bold" />

                        <TextView
                            style="@style/TextCaption"
                            android:layout_width="match_parent"
                            android:layout_height="wrap_content"
                            android:layout_marginTop="2dp"
                            android:ellipsize="end"
                            android:maxLines="1"
                            android:text="@string/together_total"
                            android:textColor="@color/nm_text_dim" />
                    </LinearLayout>
                </com.google.android.material.card.MaterialCardView>

                <com.google.android.material.card.MaterialCardView
                    android:id="@+id/cardStatFriends"
                    android:layout_width="0dp"
                    android:layout_height="match_parent"
                    android:layout_marginStart="6dp"
                    android:layout_weight="1"
                    app:cardBackgroundColor="@color/nm_surface"
                    app:cardCornerRadius="22dp"
                    app:cardElevation="0dp"
                    app:strokeColor="@color/nm_stroke"
                    app:strokeWidth="1dp"></com.google.android.material.card.MaterialCardView>
            </LinearLayout>

            <!-- Админ -->
            <com.google.android.material.card.MaterialCardView
                android:id="@+id/cardAdmin"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="12dp"
                android:clickable="true"
                android:focusable="true"
                android:visibility="gone"
                app:cardBackgroundColor="@color/nm_surface"
                app:cardCornerRadius="22dp"
                app:cardElevation="0dp"
                app:strokeColor="@color/nm_stroke"
                app:strokeWidth="1dp">

                <LinearLayout
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:gravity="center_vertical"
                    android:orientation="horizontal"
                    android:padding="14dp">

                    <TextView
                        android:layout_width="wrap_content"
                        android:layout_height="wrap_content"
                        android:text="🛠"
                        android:textSize="22sp" />

                    <LinearLayout
                        android:layout_width="0dp"
                        android:layout_height="wrap_content"
                        android:layout_marginStart="12dp"
                        android:layout_weight="1"
                        android:orientation="vertical">

                        <TextView
                            android:layout_width="match_parent"
                            android:layout_height="wrap_content"
                            android:text="Управление аккаунтами"
                            android:textColor="@color/white"
                            android:textSize="15sp"
                            android:textStyle="bold" />

                        <TextView
                            style="@style/TextCaption"
                            android:layout_width="match_parent"
                            android:layout_height="wrap_content"
                            android:layout_marginTop="2dp"
                            android:text="Имена, почты, время просмотра, огоньки"
                            android:textColor="@color/nm_text_dim" />
                    </LinearLayout>

                    <ImageView
                        android:layout_width="22dp"
                        android:layout_height="22dp"
                        android:importantForAccessibility="no"
                        android:src="@drawable/ic_chevron_right"
                        android:tint="@color/nm_text_dim" />
                </LinearLayout>
            </com.google.android.material.card.MaterialCardView>

            <!-- Недавние видео -->
            <LinearLayout
                android:id="@+id/headerRecent"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="30dp"
                android:gravity="center_vertical"
                android:orientation="horizontal">

                <TextView
                    style="@style/TextTitle"
                    android:layout_width="0dp"
                    android:layout_height="wrap_content"
                    android:layout_weight="1"
                    android:text="@string/recent_videos"
                    android:textSize="17sp" />

                <TextView
                    android:id="@+id/txtRecentCount"
                    android:layout_width="wrap_content"
                    android:layout_height="wrap_content"
                    android:background="@drawable/nm_chip"
                    android:paddingStart="10dp"
                    android:paddingTop="4dp"
                    android:paddingEnd="10dp"
                    android:paddingBottom="4dp"
                    android:textColor="@color/nm_accent"
                    android:textSize="12sp"
                    android:textStyle="bold" />
            </LinearLayout>

            <com.google.android.material.card.MaterialCardView
                android:id="@+id/layoutEmpty"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="12dp"
                android:clickable="true"
                android:focusable="true"
                app:cardBackgroundColor="@color/nm_surface"
                app:cardCornerRadius="22dp"
                app:cardElevation="0dp"
                app:strokeColor="@color/nm_stroke"
                app:strokeWidth="1dp">

                <LinearLayout
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:gravity="center_vertical"
                    android:orientation="horizontal"
                    android:padding="18dp">

                    <FrameLayout
                        android:layout_width="52dp"
                        android:layout_height="52dp"
                        android:background="@drawable/nm_icon_soft">

                        <ImageView
                            android:layout_width="24dp"
                            android:layout_height="24dp"
                            android:layout_gravity="center"
                            android:importantForAccessibility="no"
                            android:src="@drawable/ic_video"
                            android:tint="@color/nm_accent" />
                    </FrameLayout>

                    <LinearLayout
                        android:layout_width="0dp"
                        android:layout_height="wrap_content"
                        android:layout_marginStart="14dp"
                        android:layout_weight="1"
                        android:orientation="vertical">

                        <TextView
                            android:layout_width="wrap_content"
                            android:layout_height="wrap_content"
                            android:text="@string/recent_empty_title"
                            android:textColor="@color/white"
                            android:textSize="15sp"
                            android:textStyle="bold" />

                        <TextView
                            style="@style/TextBody"
                            android:layout_width="match_parent"
                            android:layout_height="wrap_content"
                            android:layout_marginTop="3dp"
                            android:text="@string/recent_empty"
                            android:textColor="@color/nm_text_dim"
                            android:textSize="13sp" />
                    </LinearLayout>
                </LinearLayout>
            </com.google.android.material.card.MaterialCardView>

            <androidx.recyclerview.widget.RecyclerView
                android:id="@+id/recyclerRecent"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="12dp"
                android:clipToPadding="false"
                android:nestedScrollingEnabled="false" />

            <View
                android:layout_width="match_parent"
                android:layout_height="0dp"
                android:layout_weight="1"
                android:importantForAccessibility="no" />

            <!-- Подвал -->
            <LinearLayout
                android:id="@+id/layoutFooter"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="28dp"
                android:gravity="center_horizontal"
                android:orientation="vertical">

                <FrameLayout
                    android:id="@+id/btnWeb"
                    android:layout_width="40dp"
                    android:layout_height="40dp"
                    android:background="@drawable/nm_circle"
                    android:clickable="true"
                    android:contentDescription="nearly-app.web.app"
                    android:focusable="true"
                    android:foreground="?attr/selectableItemBackgroundBorderless">

                    <ImageView
                        android:layout_width="20dp"
                        android:layout_height="20dp"
                        android:layout_gravity="center"
                        android:importantForAccessibility="no"
                        android:src="@drawable/ic_globe"
                        android:tint="@color/nm_text_dim" />
                </FrameLayout>

                <TextView
                    style="@style/TextCaption"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:layout_marginTop="12dp"
                    android:gravity="center"
                    android:text="💜 Приложение Nearly для совместного просмотра разработано Мельником, 2026"
                    android:textColor="@color/nm_text_dim" />

                <LinearLayout
                    android:id="@+id/rowContact"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:layout_marginTop="16dp"
                    android:gravity="center"
                    android:orientation="horizontal">

                    <FrameLayout
                        android:id="@+id/contactAvatar"
                        android:layout_width="36dp"
                        android:layout_height="36dp"
                        android:background="@drawable/bg_contact_circle"
                        android:clickable="true"
                        android:contentDescription="Фото"
                        android:focusable="true">

                        <ImageView
                            android:id="@+id/imgContact"
                            android:layout_width="match_parent"
                            android:layout_height="match_parent"
                            android:importantForAccessibility="no"
                            android:scaleType="centerCrop"
                            android:visibility="gone" />

                        <ImageView
                            android:id="@+id/icContactPlus"
                            android:layout_width="18dp"
                            android:layout_height="18dp"
                            android:layout_gravity="center"
                            android:importantForAccessibility="no"
                            android:src="@drawable/ic_add"
                            android:tint="@color/nm_accent" />
                    </FrameLayout>

                    <TextView
                        android:id="@+id/txtContact"
                        android:layout_width="wrap_content"
                        android:layout_height="wrap_content"
                        android:layout_marginStart="10dp"
                        android:background="?attr/selectableItemBackground"
                        android:clickable="true"
                        android:focusable="true"
                        android:paddingTop="8dp"
                        android:paddingBottom="8dp"
                        android:text="Связаться с Мельником"
                        android:textColor="@color/nm_accent"
                        android:textSize="14sp"
                        android:textStyle="bold" />
                </LinearLayout>

                <LinearLayout
                    android:id="@+id/rowLegal"
                    android:layout_width="match_parent"
                    android:layout_height="wrap_content"
                    android:layout_marginTop="10dp"
                    android:gravity="center_vertical"
                    android:orientation="horizontal">

                    <TextView
                        android:id="@+id/txtTerms"
                        android:layout_width="0dp"
                        android:layout_height="wrap_content"
                        android:layout_weight="1"
                        android:background="?attr/selectableItemBackground"
                        android:clickable="true"
                        android:focusable="true"
                        android:gravity="center"
                        android:paddingTop="8dp"
                        android:paddingBottom="8dp"
                        android:text="Условия пользования"
                        android:textColor="@color/nm_text_dim"
                        android:textSize="12sp" />

                    <View
                        android:layout_width="1dp"
                        android:layout_height="14dp"
                        android:background="@color/nm_stroke"
                        android:importantForAccessibility="no" />

                    <TextView
                        android:id="@+id/txtPrivacy"
                        android:layout_width="0dp"
                        android:layout_height="wrap_content"
                        android:layout_weight="1"
                        android:background="?attr/selectableItemBackground"
                        android:clickable="true"
                        android:focusable="true"
                        android:gravity="center"
                        android:paddingTop="8dp"
                        android:paddingBottom="8dp"
                        android:text="Политика конфиденциальности"
                        android:textColor="@color/nm_text_dim"
                        android:textSize="12sp" />
                </LinearLayout>

                <TextView
                    android:id="@+id/txtVersion"
                    style="@style/TextCaption"
                    android:layout_width="wrap_content"
                    android:layout_height="wrap_content"
                    android:layout_marginTop="4dp"
                    android:gravity="center"
                    android:padding="6dp"
                    android:text="Версия"
                    android:textColor="@color/nm_text_dim" />
            </LinearLayout>
        </LinearLayout>
    </com.melnikgames.rave.SpringScrollView>
</FrameLayout>
EOF

# ---------- элемент списка "Недавние видео" ----------
cat > $RES/layout/item_recent.xml <<'EOF'
<?xml version="1.0" encoding="utf-8"?>
<com.google.android.material.card.MaterialCardView xmlns:android="http://schemas.android.com/apk/res/android"
    xmlns:app="http://schemas.android.com/apk/res-auto"
    android:id="@+id/cardRecent"
    android:layout_width="match_parent"
    android:layout_height="wrap_content"
    android:layout_marginBottom="10dp"
    android:clickable="true"
    android:focusable="true"
    app:cardBackgroundColor="@color/nm_surface"
    app:cardCornerRadius="20dp"
    app:cardElevation="0dp"
    app:strokeColor="@color/nm_stroke"
    app:strokeWidth="1dp">

    <LinearLayout
        android:layout_width="match_parent"
        android:layout_height="wrap_content"
        android:gravity="center_vertical"
        android:orientation="horizontal"
        android:padding="10dp">

        <FrameLayout
            android:layout_width="60dp"
            android:layout_height="60dp"
            android:background="@drawable/nm_thumb"
            android:clipToOutline="true">

            <ImageView
                android:id="@+id/imgThumb"
                android:layout_width="match_parent"
                android:layout_height="match_parent"
                android:scaleType="centerCrop" />

            <ImageView
                android:layout_width="28dp"
                android:layout_height="28dp"
                android:layout_gravity="center"
                android:background="@drawable/bg_scrim_circle"
                android:padding="6dp"
                android:src="@drawable/ic_play" />
        </FrameLayout>

        <LinearLayout
            android:layout_width="0dp"
            android:layout_height="wrap_content"
            android:layout_marginStart="14dp"
            android:layout_weight="1"
            android:orientation="vertical">

            <TextView
                android:id="@+id/txtName"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:ellipsize="end"
                android:maxLines="2"
                android:textColor="@color/white"
                android:textSize="15sp"
                android:textStyle="bold" />

            <TextView
                android:id="@+id/txtInfo"
                style="@style/TextCaption"
                android:layout_width="match_parent"
                android:layout_height="wrap_content"
                android:layout_marginTop="4dp"
                android:textColor="@color/nm_text_dim" />
        </LinearLayout>

        <ImageView
            android:layout_width="22dp"
            android:layout_height="22dp"
            android:layout_marginStart="6dp"
            android:importantForAccessibility="no"
            android:src="@drawable/ic_chevron_right"
            android:tint="@color/nm_text_dim" />
    </LinearLayout>
</com.google.android.material.card.MaterialCardView>
EOF

# ---------- спокойные анимации (без бликов, морфинга и качания) ----------
cat > $SRC/IdleAnimations.kt <<'EOF'
package com.melnikgames.rave

import android.animation.ObjectAnimator
import android.view.View
import android.view.ViewGroup
import android.view.animation.AccelerateDecelerateInterpolator
import android.view.animation.LinearInterpolator
import com.melnikgames.rave.databinding.ActivityMainBinding

object IdleAnimations {
    fun start(b: ActivityMainBinding): List<ObjectAnimator> {
        val out = ArrayList<ObjectAnimator>()
        unclip(b.tutorialCard)
        b.cardStatTime.findViewById<View>(R.id.clockMinHand)?.let { spin(it, 6000, out) }
        b.cardStatTime.findViewById<View>(R.id.clockHourHand)?.let { spin(it, 72000, out) }
        if (!Store(b.root.context).tutorialSeen()) pulse(b.tutorialCard, 1f, 1.06f, 1200, out)
        return out
    }

    private fun unclip(v: View?) {
        var p: View? = v
        while (p != null) {
            (p as? ViewGroup)?.let {
                it.clipChildren = false
                it.clipToPadding = false
            }
            p = p.parent as? View
        }
    }

    private fun spin(v: View, ms: Long, out: MutableList<ObjectAnimator>) {
        val a = ObjectAnimator.ofFloat(v, "rotation", 0f, 360f)
        a.duration = ms
        a.repeatCount = ObjectAnimator.INFINITE
        a.repeatMode = ObjectAnimator.RESTART
        a.interpolator = LinearInterpolator()
        a.start()
        out.add(a)
    }

    private fun pulse(v: View, from: Float, to: Float, ms: Long, out: MutableList<ObjectAnimator>) {
        val a = ObjectAnimator.ofPropertyValuesHolder(
            v,
            android.animation.PropertyValuesHolder.ofFloat("scaleX", from, to),
            android.animation.PropertyValuesHolder.ofFloat("scaleY", from, to)
        )
        a.duration = ms
        a.repeatCount = ObjectAnimator.INFINITE
        a.repeatMode = ObjectAnimator.REVERSE
        a.interpolator = AccelerateDecelerateInterpolator()
        a.start()
        out.add(a)
    }
}
EOF

# ---------- карточка огонька в меню ----------
cat > $SRC/StreakCardStyle.kt <<'EOF'
package com.melnikgames.rave

import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.view.View
import android.widget.FrameLayout
import com.google.android.material.card.MaterialCardView

object StreakCardStyle {
    fun stroke(card: FrameLayout) {
        (card as? MaterialCardView)?.strokeColor = 0x66B794F6.toInt()
    }

    fun apply(root: View, alive: Boolean) {
        val d = root.resources.displayMetrics.density
        val card = root.parent as? MaterialCardView
        val r = card?.radius ?: (22f * d)
        val base = GradientDrawable(
            GradientDrawable.Orientation.TL_BR,
            if (alive) intArrayOf(0xFF2E1170.toInt(), 0xFF120826.toInt())
            else intArrayOf(0xFF1D1830.toInt(), 0xFF0E0B17.toInt())
        ).apply { cornerRadius = r }
        val glow = GradientDrawable().apply {
            gradientType = GradientDrawable.RADIAL_GRADIENT
            gradientRadius = 120f * d
            setGradientCenter(0.8f, 0.3f)
            colors = if (alive) intArrayOf(0x73FF8A2B, 0x00FF8A2B) else intArrayOf(0x1FFFFFFF, 0x00FFFFFF)
            cornerRadius = r
        }
        root.background = LayerDrawable(arrayOf(base, glow))
    }
}
EOF

# ---------- меню огоньков: точечные правки StreakUi.kt ----------
SU=$SRC/StreakUi.kt
if [ -f "$SU" ]; then
  sed -i \
    -e 's|MaterialAlertDialogBuilder(a)|MaterialAlertDialogBuilder(a, R.style.ThemeOverlay_Nearly_StreakDialog)|g' \
    -e 's|private val HOT = 0xFFFF8A2B.toInt()|private val HOT = 0xFF9F6BFF.toInt()|' \
    -e 's|textSize = 18f|textSize = 30f|' \
    -e 's|setPadding(0, a.dp(8), 0, a.dp(8))|setPadding(a.dp(12), a.dp(10), a.dp(12), a.dp(10))|g' \
    -e 's|setBackgroundResource(tv.resourceId)|background = android.graphics.drawable.RippleDrawable(android.content.res.ColorStateList.valueOf(0x33FFFFFF), GradientDrawable().apply { cornerRadius = a.dp(18).toFloat(); setColor(0x26A78BFA); setStroke(a.dp(1), 0x33A78BFA) }, null)|g' \
    -e 's|col.addView(row, LinearLayout.LayoutParams(MATCH, WRAP))|col.addView(row, LinearLayout.LayoutParams(MATCH, WRAP).also { it.bottomMargin = a.dp(8) })|g' \
    -e 's|top.addView(fire(a, 64, days > 0, false, FlameView.rankOf(days)))|top.addView(fire(a, 88, days > 0, false, FlameView.rankOf(days)))|' \
    -e 's|label(a, days.toString(), 44f, main, true)|label(a, days.toString(), 56f, main, true)|' \
    "$SU"
else
  echo "StreakUi.kt не найден, меню огоньков не изменено."
fi

echo ""
echo "=== Что изменено ==="
echo " - палитра: чёрный фон с фиолетовым отливом, фиолетовые акценты"
echo " - 'Создать комнату': градиентная фиолетовая плитка со свечением, кольцами, стеклянной иконкой и круглой кнопкой-стрелкой"
echo " - карточка огонька: тёмно-фиолетовый градиент с тёплым свечением за пламенем, крупный счётчик, фиолетовая рамка"
echo " - меню огоньков: тёмно-фиолетовые скруглённые диалоги, строки-карточки, крупное пламя и счётчик в деталях серии"
echo ""

# ---------- пуш в GitHub (запускает сборку) ----------
URL="https://x-access-token:${GH_TOKEN}@github.com/${GH_USER}/${GH_REPO}.git"

BRANCH=$(git ls-remote --symref "$URL" HEAD 2>/dev/null | awk '/^ref:/{sub("refs/heads/","",$2);print $2}')
[ -z "$BRANCH" ] && BRANCH=main

if [ ! -d .git ]; then
  git init -q
  git fetch -q "$URL" "$BRANCH" && git reset -q FETCH_HEAD
  git checkout -q -B "$BRANCH" 2>/dev/null
fi

git add -A
if git diff --cached --quiet; then
  echo "Нет изменений для коммита."
else
  git -c user.name="$GH_USER" -c user.email="$GH_USER@users.noreply.github.com" \
    commit -q -m "Violet menu, new create button, streak redesign"
fi

if git push "$URL" "HEAD:$BRANCH"; then
  echo "Отправлено в ${GH_USER}/${GH_REPO} (${BRANCH}). Сборка пойдёт на GitHub."
else
  echo "Пуш не удался. Если ветка на GitHub впереди, сделай pull и запусти скрипт снова."
  exit 1
fi
