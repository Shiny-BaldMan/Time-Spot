package com.example.timecaptule

import android.Manifest
import android.content.pm.PackageManager
import android.content.Intent
import android.app.DatePickerDialog
import android.app.TimePickerDialog
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.net.Uri
import android.provider.Settings
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Looper
import android.graphics.Color
import android.view.View
import android.view.Gravity
import android.view.ViewGroup
import android.graphics.drawable.GradientDrawable
import android.webkit.WebView
import android.webkit.WebViewClient
import android.content.res.ColorStateList
import android.webkit.GeolocationPermissions
import com.google.android.material.button.MaterialButtonToggleGroup
import com.google.android.material.bottomnavigation.BottomNavigationView
import com.google.android.material.textfield.TextInputLayout
import androidx.core.widget.doAfterTextChanged
import androidx.core.view.doOnPreDraw
import android.widget.*
import androidx.activity.OnBackPressedCallback
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale

/** Firebase accounts with a local capsule preview. */
class MainActivity : AppCompatActivity() {
    private val accounts by lazy { AuthRepository() }
    private val social by lazy { SocialRepository() }
    private val capsuleStore by lazy { CapsuleRepository() }
    private val prefs get() = getSharedPreferences("capsules_${accounts.currentUser?.uid ?: "guest"}", MODE_PRIVATE)
    private lateinit var body: LinearLayout
    private var pageScroll: ScrollView? = null
    private var mapWebView: WebView? = null
    private var locationStatus: TextView? = null
    private var currentLocation: Location? = null
    private var lastRenderedLocation: Location? = null
    private var lastMapLoadAt = 0L
    private var locationUpdatesActive = false
    private var oneShotListener: LocationListener? = null
    private var selectedTab = R.id.nav_map
    private val locationManager by lazy { getSystemService(LOCATION_SERVICE) as LocationManager }
    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            currentLocation = location
            renderCurrentLocation(location)
        }
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
        override fun onProviderEnabled(provider: String) = Unit
        override fun onProviderDisabled(provider: String) = Unit
    }
    private var timer: CountDownTimer? = null
    private var screen = "home"
    private val dates = SimpleDateFormat("yyyy.MM.dd HH:mm", Locale.KOREA)
    private val selectedFriendIds = linkedSetOf<String>()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when (screen) {
                    "auth", "splash", "map" -> finish()
                    "compose", "detail" -> showSelectedTab()
                    else -> home()
                }
            }
        })
        splash()
    }

    private fun splash() {
        screen = "splash"
        setContentView(R.layout.activity_splash)
        val root = findViewById<View>(R.id.splashRoot)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            view.setPadding(dp(32) + bars.left, dp(32) + bars.top, dp(32) + bars.right, dp(32) + bars.bottom)
            insets
        }
        root.doOnPreDraw {
            if (accounts.currentUser == null) {
                auth()
            } else {
                accounts.ensureProfile().addOnCompleteListener { task ->
                    if (!isFinishing && !isDestroyed && screen == "splash") {
                        if (task.isSuccessful) home() else auth(accounts.errorMessage(task.exception))
                    }
                }
            }
        }
    }

    private fun auth(initialMessage: String? = null) {
        timer?.cancel()
        screen = "auth"
        setContentView(R.layout.activity_main)
        ViewCompat.setOnApplyWindowInsetsListener(findViewById(R.id.main)) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars() or WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
            insets
        }
        val nickname = findViewById<EditText>(R.id.nicknameInput)
        val password = findViewById<EditText>(R.id.passwordInput)
        val nicknameLayout = findViewById<TextInputLayout>(R.id.nicknameLayout)
        val passwordLayout = findViewById<TextInputLayout>(R.id.passwordLayout)
        val status = findViewById<TextView>(R.id.authStatus)
        val submit = findViewById<Button>(R.id.authSubmit)
        val tabs = findViewById<MaterialButtonToggleGroup>(R.id.authTabs)
        var signup = false
        var busy = false
        fun message(text: String) {
            status.text = text
            status.visibility = View.VISIBLE
        }
        fun validNickname(): Boolean {
            val valid = accounts.isValidNickname(accounts.normalizeNickname(nickname.text.toString()))
            nicknameLayout.error = if (valid) null else "영문, 숫자, 밑줄로 2~20자를 입력해 주세요."
            return valid
        }
        fun loading(value: Boolean) {
            busy = value
            nickname.isEnabled = !value
            password.isEnabled = !value
            submit.isEnabled = !value
            for (index in 0 until tabs.childCount) tabs.getChildAt(index).isEnabled = !value
            findViewById<View>(R.id.previewButton).isEnabled = !value
            submit.text = if (value) "처리 중…" else if (signup) "가입하기" else "로그인"
        }
        nickname.doAfterTextChanged {
            nicknameLayout.error = null
            status.visibility = View.GONE
        }
        password.doAfterTextChanged {
            passwordLayout.error = null
            status.visibility = View.GONE
        }
        findViewById<MaterialButtonToggleGroup>(R.id.authTabs).addOnButtonCheckedListener { _, id, checked ->
            if (checked) {
                signup = id == R.id.signupTab
                findViewById<TextView>(R.id.authTitle).text = if (signup) "나만의 이름으로 시작해요" else "다시 만나 반가워요"
                findViewById<TextView>(R.id.authDescription).text = if (signup) "닉네임과 비밀번호, 두 가지면 충분해요." else "닉네임과 비밀번호로 기억을 이어 가세요."
                findViewById<View>(R.id.signupNote).visibility = if (signup) View.VISIBLE else View.GONE
                findViewById<View>(R.id.recoveryButton).visibility = if (signup) View.GONE else View.VISIBLE
                nicknameLayout.helperText = if (signup) "영문·숫자·밑줄 2~20자 · 대소문자 구분 없음" else null
                passwordLayout.helperText = if (signup) "비밀번호는 8자 이상 입력해 주세요." else null
                submit.text = if (signup) "가입하기" else "로그인"
                password.text.clear()
                nicknameLayout.error = null
                passwordLayout.error = null
                status.visibility = View.GONE
            }
        }
        submit.setOnClickListener {
            if (busy) return@setOnClickListener
            val nameValid = validNickname()
            val passwordValid = if (signup) password.text.length >= 8 else password.text.isNotEmpty()
            passwordLayout.error = if (passwordValid) null else if (signup) "8자 이상 입력해 주세요." else "비밀번호를 입력해 주세요."
            if (nameValid && passwordValid) {
                loading(true)
                status.visibility = View.GONE
                val name = accounts.normalizeNickname(nickname.text.toString())
                val secret = password.text.toString()
                val request = if (signup) accounts.signUp(name, secret) else accounts.signIn(name, secret)
                request.addOnCompleteListener { task ->
                    if (isFinishing || isDestroyed || screen != "auth") return@addOnCompleteListener
                    loading(false)
                    if (task.isSuccessful) {
                        selectedTab = R.id.nav_map
                        val keyboard = getSystemService(INPUT_METHOD_SERVICE) as android.view.inputmethod.InputMethodManager
                        keyboard.hideSoftInputFromWindow(password.windowToken, 0)
                        password.text.clear()
                        home()
                    } else {
                        message(accounts.errorMessage(task.exception))
                    }
                }
            }
        }
        password.setOnEditorActionListener { _, action, _ ->
            if (action == android.view.inputmethod.EditorInfo.IME_ACTION_DONE) {
                submit.performClick()
                true
            } else false
        }
        findViewById<View>(R.id.recoveryButton).setOnClickListener {
            message("이메일을 등록하지 않는 방식이라 이메일 비밀번호 복구는 지원하지 않아요.")
        }
        findViewById<View>(R.id.previewButton).setOnClickListener {
            accounts.signOut()
            selectedTab = R.id.nav_map
            home()
        }
        initialMessage?.let { message(it) }
    }

    private fun page(name: String, title: String, subtitle: String) {
        timer?.cancel()
        stopLocationUpdates()
        mapWebView?.apply { stopLoading(); destroy() }
        mapWebView = null
        pageScroll = null
        locationStatus = null
        screen = name
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(getColor(R.color.spot_background))
        }
        val brand = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(8))
            setBackgroundColor(getColor(R.color.spot_background))
        }
        brand.addView(ImageView(this).apply {
            setImageResource(R.drawable.ic_capsule)
            contentDescription = null
        }, LinearLayout.LayoutParams(dp(30), dp(30)).apply { marginEnd = dp(10) })
        brand.addView(TextView(this).apply {
            text = "TIME SPOT"
            textSize = 15f
            setTextColor(getColor(R.color.spot_ink))
            typeface = android.graphics.Typeface.DEFAULT_BOLD
        })
        root.addView(brand, LinearLayout.LayoutParams(-1, dp(52)))

        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(22), dp(12), dp(22), dp(16))
            setBackgroundColor(getColor(R.color.spot_background))
        }
        if (name == "map") {
            root.addView(body, LinearLayout.LayoutParams(-1, 0, 1f))
        } else {
            val scroll = ScrollView(this).apply { isFillViewport = true }
            scroll.clipToPadding = false
            scroll.addView(body)
            root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
            pageScroll = scroll
        }

        val nav = BottomNavigationView(this).apply {
            inflateMenu(R.menu.main_navigation)
            selectedItemId = selectedTab
            itemIconTintList = navigationTint()
            itemTextColor = navigationTint()
            labelVisibilityMode = BottomNavigationView.LABEL_VISIBILITY_LABELED
            itemIconSize = dp(23)
            itemActiveIndicatorColor = ColorStateList.valueOf(getColor(R.color.spot_nav_indicator))
            elevation = 0f
            setBackgroundColor(getColor(R.color.spot_surface))
            setOnItemSelectedListener { item ->
                selectedTab = item.itemId
                showSelectedTab()
                true
            }
            setOnItemReselectedListener { item ->
                if (screen !in setOf("map", "friends", "capsules", "settings")) {
                    selectedTab = item.itemId
                    showSelectedTab()
                }
            }
        }
        root.addView(nav, LinearLayout.LayoutParams(-1, -2))
        setContentView(root)
        ViewCompat.setOnApplyWindowInsetsListener(root) { view, insets ->
            val bars = insets.getInsets(WindowInsetsCompat.Type.systemBars())
            val ime = insets.getInsets(WindowInsetsCompat.Type.ime())
            view.setPadding(bars.left, bars.top, bars.right, 0)
            nav.setPadding(nav.paddingLeft, nav.paddingTop, nav.paddingRight, bars.bottom)
            pageScroll?.setPadding(0, 0, 0, (ime.bottom - bars.bottom).coerceAtLeast(0))
            insets
        }
        label(title, 26)
        if (subtitle.isNotBlank()) label(subtitle, 15)
    }
    private fun home() {
        selectedTab = R.id.nav_map
        lastRenderedLocation = null
        lastMapLoadAt = 0L
        page("map", "지도", "현재 위치를 중심으로 주변을 확인하세요.")
        locationStatus = label("현재 위치를 확인하고 있어요…", 14)
        button("현재 위치로 이동") { requestCurrentLocation() }

        android.util.Log.d("MapDebug", "1. home() 함수 진입 및 WebView 생성 시작")

        val map = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
            settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_ALWAYS_ALLOW
            settings.userAgentString = "${settings.userAgentString} TimeSpot/1.0"

            // 의심 지점 A: 지오로케이션 권한 요청 프롬프트 호출 여부 확인
            webChromeClient = object : android.webkit.WebChromeClient() {
                override fun onGeolocationPermissionsShowPrompt(
                    origin: String?,
                    callback: android.webkit.GeolocationPermissions.Callback?
                ) {
                    android.util.Log.d("MapDebug", "2. WebChromeClient: 지오로케이션 권한 요청 승인 처리 (origin: $origin)")
                    callback?.invoke(origin, true, false)
                }
                override fun onConsoleMessage(consoleMessage: android.webkit.ConsoleMessage?): Boolean {
                    android.util.Log.d("MapJS", "${consoleMessage?.message()} -- Line ${consoleMessage?.lineNumber()} of ${consoleMessage?.sourceId()}")
                    return true
                }
            }



            webViewClient = object : WebViewClient() {
                override fun onPageStarted(
                    view: WebView?,
                    url: String?,
                    favicon: android.graphics.Bitmap?
                ) {
                    android.util.Log.d("MapDebug", "3. WebView 로드 시작: url = $url")
                    locationStatus?.text = "지도를 불러오는 중…"
                }

                override fun onPageFinished(view: WebView?, url: String?) {
                    android.util.Log.d("MapDebug", "4. WebView 로드 완료 (onPageFinished 호출됨)")
                    locationStatus?.text = "현재 위치 주변 지도"

                    if (accounts.currentUser == null) {

                        val items = capsules()
                        val escapedJson = items.toString().replace("'", "\\'")
                        view?.evaluateJavascript("setCapsuleMarkers('$escapedJson')", null)
                    } else {
                    capsuleStore.listVisible().addOnCompleteListener { task ->
                        if (task.isSuccessful && !isFinishing && !isDestroyed) {
                            val list = task.result
                            val jsonArray = JSONArray()
                            list.forEach { cap ->
                                val obj = JSONObject().apply {
                                    put(
                                        "title",
                                        if (cap.ownerUid == accounts.currentUser?.uid) cap.title else "${cap.ownerNickname}님의 캡슐 · ${cap.title}"
                                    )
                                    put("place", cap.place)
                                    put("content", cap.content)
                                    put("opensAt", cap.opensAtMillis)
                                    // SharedCapsule 모델에 lat, lng 필드가 있다고 가정 (없다면 추가 필요)
                                    put("lat", cap.lat)
                                    put("lng", cap.lng)
                                }
                                jsonArray.put(obj)
                            }
                            val escapedJson = jsonArray.toString().replace("'", "\\'")
                            view?.evaluateJavascript("setCapsuleMarkers('$escapedJson')", null)
                        }
                    }
                }
            }


                override fun onReceivedError(
                    view: WebView?,
                    request: android.webkit.WebResourceRequest?,
                    error: android.webkit.WebResourceError?
                ) {
                    // 의심 지점 B: 메인 프레임 로드 실패 시 에러 내용 확인
                    android.util.Log.e("MapDebug", "X. WebView 에러 발생: ${error?.description}, code: ${error?.errorCode}")
                    if (request?.isForMainFrame == true) locationStatus?.text = "지도를 불러오지 못했어요. 인터넷 연결을 확인해 주세요."
                }
            }
            setBackgroundColor(Color.WHITE)

            val htmlContent = """
            <!DOCTYPE html>
            <html>
            <head>
                <meta name="viewport" content="width=device-width, initial-scale=1.0">
                <style>
                    html, body, #map { height: 100%; margin: 0; padding: 0; }
                </style>
                <script>
                    let map;
                    let marker;
                    let isMapReady = false;
                    let pendingLocation = null;
                    let capsuleMarkers = [];
                    let infoWindow;

                    function initMap() {
                        const defaultLocation = { lat: 37.5665, lng: 126.9780 };
                        map = new google.maps.Map(document.getElementById("map"), {
                            zoom: 15,
                            center: defaultLocation,
                        });
                        marker = new google.maps.Marker({
                            position: defaultLocation,
                            map: map,
                            title: "현재 위치",
                        });
                        
                        infoWindow = new google.maps.InfoWindow();
                        isMapReady = true;
                        
                        if (pendingLocation) {
                            updateMapLocation(pendingLocation.lat, pendingLocation.lng);
                            pendingLocation = null;
                        }
                    }

                    function updateMapLocation(lat, lng) {
                        if (!isMapReady || !map) {
                            pendingLocation = { lat: lat, lng: lng };
                            return;
                        }
                        const newLatLng = { lat: lat, lng: lng };
                        map.setCenter(newLatLng);
                        if (marker) {
                            marker.setPosition(newLatLng);
                        }
                    }

                    // 저장된 캡슐 목록을 받아 지도 위에 마커를 찍고 클릭 이벤트 부여
                    function setCapsuleMarkers(jsonString) {
                        if (!isMapReady || !map) return;
                        
                        // 기존 마커 초기화
                        capsuleMarkers.forEach(m => m.setMap(null));
                        capsuleMarkers = [];

                        try {
                            const capsules = JSON.parse(jsonString);
                            capsules.forEach(cap => {
                                if (cap.lat && cap.lng) {
                                  const capMarker = new google.maps.Marker({
                                        position: { lat: cap.lat, lng: cap.lng },
                                        map: map,
                                        title: cap.title
                                    });

                                    // 마커 클릭 시 이름과 장소를 담은 인포윈도우 표시
                                    capMarker.addListener("click", () => {
                                        const content = `
                                            <div style="padding:6px; color:#000; font-family:sans-serif;">
                                                <strong style="font-size:14px;">${'$'}{cap.title}</strong><br>
                                                <span style="font-size:12px; color:#555;">📍 ${'$'}{cap.place}</span>
                                            </div>
                                        `;
                                        infoWindow.setContent(content);
                                        infoWindow.open(map, capMarker);
                                    });

                                    capsuleMarkers.push(capMarker);
                                }
                            });
                        } catch (e) {
                            console.error("Error parsing capsule markers", e);
                        }
                    }
                </script>
                <script async defer src="https://maps.googleapis.com/maps/api/js?key=AIzaSyC3a4FBTAdKaR9BMSVUd-UmpFBcNrrdUWg&callback=initMap"></script>
            </head>
            <body>
                <div id="map"></div>
            </body>
            </html>
            """.trimIndent()

            android.util.Log.d("MapDebug", "5. loadDataWithBaseURL 호출 직전")
            loadDataWithBaseURL("https://localhost", htmlContent, "text/html", "UTF-8", null)
        }

        mapWebView = map
        body.addView(map, LinearLayout.LayoutParams(-1, 0, 1f))
        label("© Google Maps", 12)
        requestCurrentLocation()
    }

    //디버깅용 출력문이 제거된 home함수
//    private fun home() {
//        selectedTab = R.id.nav_map
//        lastRenderedLocation = null
//        lastMapLoadAt = 0L
//        page("map", "지도", "현재 위치를 중심으로 주변을 확인하세요.")
//        locationStatus = label("현재 위치를 확인하고 있어요…", 14)
//        button("현재 위치로 이동") { requestCurrentLocation() }
//        val map = WebView(this).apply {
//            settings.javaScriptEnabled = true
//            settings.domStorageEnabled = true
//
//            settings.cacheMode = android.webkit.WebSettings.LOAD_DEFAULT
//            settings.userAgentString = "${settings.userAgentString} TimeSpot/1.0"
//
//            webChromeClient = object : android.webkit.WebChromeClient() {
//                override fun onGeolocationPermissionsShowPrompt(
//                    origin: String?,
//                    callback: GeolocationPermissions.Callback?
//                ) {
//                    callback?.invoke(origin, true,false)
//                }
//            }
//
//            webViewClient = object : WebViewClient() {
//                override fun onPageStarted(view: WebView?, url: String?, favicon: android.graphics.Bitmap?) {
//                    locationStatus?.text = "지도를 불러오는 중…"
//                }
//                override fun onPageFinished(view: WebView?, url: String?) {
//                    locationStatus?.text = "현재 위치 주변 지도"
//                }
//                override fun onReceivedError(
//                    view: WebView?,
//                    request: android.webkit.WebResourceRequest?,
//                    error: android.webkit.WebResourceError?
//                ) {
//                    if (request?.isForMainFrame == true) locationStatus?.text = "지도를 불러오지 못했어요. 인터넷 연결을 확인해 주세요."
//                }
//            }
//            setBackgroundColor(Color.WHITE)
//
//            val htmlContent = """
//                <!DOCTYPE html>
//                <html>
//                <head>
//                    <meta name = "viewport" content = "width = device-width, initial-scale = 1.0">
//                    <style>
//                        html, body, #map { height: 100%; margin: 0; padding: 0; }
//                    </style>
//                </head>
//                <body>
//                    <div id = "map"></div>
//                    <script>
//                        function initMap() {
//                            const currentLocation = { lat: 30, lng: 120 }; //위치데이터 연동시 값이 갱신될거라고 생각하고 임시 좌표값 넣어두기
//                            const map = new google.maps.Map(document.getElementById("map"), {
//                                zoom: 15,
//                                center: currentLocation,
//                            });
//                            new google.maps.Marker({
//                                position: currentLocation,
//                                map: map,
//                                title: "현재 위치",
//                            });
//                        function updateMapLocation(lat, lng) {
//                            if (!map) return;
//                            const newLatLng  = { lat: lat, lng: lng };
//                            map.setCenter(newLatLng);
//                            marker.setPosition(newLatLng);
//                        }
//
//                        window.onload = initMap;
//
//                    </script>
//                    <script async defer src = "https://maps.googleapis.com/maps/api/js?key=AIzaSyC3a4FBTAdKaR9BMSVUd-UmpFBcNrrdUWg&callback=initMap"></script>
//                </body>
//                </html>
//
//            """.trimIndent()
//
//            loadDataWithBaseURL("https://localhost", htmlContent, "text/html", "UTF-8", null)
//        }
//        mapWebView = map
//        body.addView(map, LinearLayout.LayoutParams(-1, 0, 1f))
//        label("© Google", 12)
//        requestCurrentLocation()
//    }

    private fun showSelectedTab() {
        when (selectedTab) {
            R.id.nav_map -> home()
            R.id.nav_friends -> friends()
            R.id.nav_capsules -> capsuleList()
            R.id.nav_settings -> settings()
        }
    }

    private fun capsuleList() {
        selectedTab = R.id.nav_capsules
        page("capsules", "캡슐", "내가 묻었거나 친구가 공유한 기억입니다.")
        button("+ 새 캡슐") { compose() }
        val listBox = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body.addView(listBox, LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(8) })
        if (accounts.currentUser == null) {
            renderLocalCapsules(listBox)
        } else {
            capsuleListState(listBox, "캡슐을 불러오는 중…", loading = true)
            capsuleStore.listVisible().addOnCompleteListener { task ->
                if (isFinishing || isDestroyed || screen != "capsules") return@addOnCompleteListener
                if (task.isSuccessful) renderCloudCapsules(listBox, task.result)
                else capsuleListState(listBox, accounts.errorMessage(task.exception))
            }
        }
    }

    /** Loading / empty / error placeholder for the capsule list. */
    private fun capsuleListState(container: LinearLayout, message: String, loading: Boolean = false) {
        container.removeAllViews()
        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(48), dp(16), dp(48))
        }
        if (loading) {
            box.addView(ProgressBar(this).apply {
                indeterminateTintList = ColorStateList.valueOf(getColor(R.color.spot_accent))
            }, LinearLayout.LayoutParams(dp(36), dp(36)).apply { bottomMargin = dp(14) })
        } else {
            box.addView(ImageView(this).apply {
                setImageResource(R.drawable.ic_capsule)
                alpha = 0.45f
                contentDescription = null
            }, LinearLayout.LayoutParams(dp(48), dp(48)).apply { bottomMargin = dp(14) })
        }
        box.addView(TextView(this).apply {
            text = message
            textSize = 15f
            gravity = Gravity.CENTER
            setTextColor(getColor(R.color.spot_muted))
        })
        container.addView(box, LinearLayout.LayoutParams(-1, -2))
    }

    /** One capsule as shown in the list, whatever its source. */
    private class CapsuleCard(
        val title: String,
        val owner: String?,
        val place: String,
        val opensAt: Long,
        val open: () -> Unit,
        val delete: (() -> Unit)?
    )

    private fun renderCapsuleCards(container: LinearLayout, cards: List<CapsuleCard>) {
        container.removeAllViews()
        if (cards.isEmpty()) {
            capsuleListState(container, "캡슐이 없습니다.\n첫 번째 기억을 묻어 보세요.")
            return
        }
        val now = System.currentTimeMillis()
        val (opened, locked) = cards.partition { it.opensAt <= now }
        fun section(title: String, items: List<CapsuleCard>) {
            if (items.isEmpty()) return
            container.addView(TextView(this).apply {
                text = "$title  ${items.size}"
                textSize = 14f
                typeface = android.graphics.Typeface.DEFAULT_BOLD
                setTextColor(getColor(R.color.spot_muted))
                setPadding(dp(2), dp(14), 0, dp(8))
            })
            items.forEach { container.addView(capsuleCardView(it, now), LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(10) }) }
        }
        section("열람 가능", opened.sortedByDescending { it.opensAt })
        section("기다리는 중", locked.sortedBy { it.opensAt })
    }

    private fun capsuleCardView(card: CapsuleCard, now: Long): View {
        val isOpen = card.opensAt <= now
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(10), dp(14))
            background = GradientDrawable().apply {
                setColor(getColor(R.color.spot_surface))
                setStroke(dp(1), getColor(if (isOpen) R.color.spot_accent else R.color.spot_border))
                cornerRadius = dp(16).toFloat()
            }
            isClickable = true
            isFocusable = true
            foreground = obtainStyledAttributes(intArrayOf(android.R.attr.selectableItemBackground)).run {
                getDrawable(0).also { recycle() }
            }
            setOnClickListener { card.open() }
        }

        val top = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
        }
        top.addView(TextView(this).apply {
            text = if (isOpen) "열람 가능" else "잠김"
            textSize = 12f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(getColor(if (isOpen) R.color.spot_accent else R.color.spot_muted))
            setPadding(dp(10), dp(4), dp(10), dp(4))
            background = GradientDrawable().apply {
                setColor(getColor(if (isOpen) R.color.spot_open_soft else R.color.spot_nav_indicator))
                cornerRadius = dp(99).toFloat()
            }
        })
        top.addView(TextView(this).apply {
            text = if (isOpen) "" else remainingText(card.opensAt - now)
            textSize = 13f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.spot_ink))
            setPadding(dp(10), 0, 0, 0)
        }, LinearLayout.LayoutParams(0, -2, 1f))
        card.delete?.let { delete ->
            top.addView(ImageButton(this).apply {
                setImageResource(R.drawable.ic_friend_delete)
                imageTintList = ColorStateList.valueOf(getColor(R.color.spot_muted))
                contentDescription = "캡슐 삭제"
                background = null
                setPadding(dp(8), dp(8), dp(8), dp(8))
                setOnClickListener { delete() }
            }, LinearLayout.LayoutParams(dp(40), dp(40)))
        } ?: top.addView(View(this), LinearLayout.LayoutParams(0, dp(40)))
        root.addView(top, LinearLayout.LayoutParams(-1, -2))

        root.addView(TextView(this).apply {
            text = card.title
            textSize = 18f
            typeface = android.graphics.Typeface.DEFAULT_BOLD
            setTextColor(getColor(R.color.spot_ink))
            maxLines = 2
            ellipsize = android.text.TextUtils.TruncateAt.END
            setPadding(0, dp(6), dp(6), 0)
        })
        card.owner?.let {
            root.addView(TextView(this).apply {
                text = "${it}님이 공유한 캡슐"
                textSize = 13f
                setTextColor(getColor(R.color.spot_accent))
                setPadding(0, dp(2), 0, 0)
            })
        }
        root.addView(View(this).apply { setBackgroundColor(getColor(R.color.spot_border)) },
            LinearLayout.LayoutParams(-1, dp(1)).apply { topMargin = dp(12); bottomMargin = dp(10); marginEnd = dp(6) })
        fun meta(name: String, value: String) = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            addView(TextView(this@MainActivity).apply {
                text = name
                textSize = 13f
                setTextColor(getColor(R.color.spot_muted))
            }, LinearLayout.LayoutParams(dp(56), -2))
            addView(TextView(this@MainActivity).apply {
                text = value
                textSize = 14f
                setTextColor(getColor(R.color.spot_ink))
                maxLines = 1
                ellipsize = android.text.TextUtils.TruncateAt.END
            }, LinearLayout.LayoutParams(0, -2, 1f))
            setPadding(0, dp(2), dp(6), dp(2))
        }
        root.addView(meta("장소", card.place.ifBlank { "-" }))
        root.addView(meta("열람일", dates.format(card.opensAt)))
        return root
    }

    private fun remainingText(millis: Long): String {
        val minutes = (millis + 59_999) / 60_000
        val hours = minutes / 60
        val days = hours / 24
        return when {
            days >= 1 -> "D-$days"
            hours >= 1 -> "${hours}시간 ${minutes % 60}분 남음"
            else -> "${minutes}분 남음"
        }
    }

    private fun confirmCapsuleDelete(message: String, onConfirm: () -> Unit) {
        AlertDialog.Builder(this)
            .setTitle("캡슐 삭제")
            .setMessage(message)
            .setNegativeButton("취소", null)
            .setPositiveButton("삭제") { _, _ -> onConfirm() }
            .show()
    }

    private fun requestCurrentLocation() {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) {
            locationStatus?.text = "현재 위치를 지도에 표시하려면 위치 권한이 필요해요."
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                LOCATION_PERMISSION_REQUEST
            )
            return
        }
        startLocationUpdates(fine)
    }

    private fun startLocationUpdates(fine: Boolean = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
        if (screen != "map" || mapWebView == null) return
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) return
        stopLocationUpdates()
        val providers = mutableListOf<String>()
        if (runCatching { locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)) {
            providers.add(LocationManager.NETWORK_PROVIDER)
        }
        if (fine && runCatching { locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)) {
            providers.add(LocationManager.GPS_PROVIDER)
        }
        if (providers.isEmpty()) {
            locationStatus?.text = "위치 서비스를 켜면 현재 위치를 표시할 수 있어요."
            return
        }
        val lastKnown = providers.mapNotNull { provider ->
            runCatching { locationManager.getLastKnownLocation(provider) }.getOrNull()
        }.maxByOrNull { it.time }
        lastKnown?.let {
            currentLocation = it
            renderCurrentLocation(it, force = true)
        }
        try {
            providers.forEach { provider ->
                locationManager.requestLocationUpdates(provider, 12_000L, 25f, locationListener, Looper.getMainLooper())
            }
            locationUpdatesActive = true
        } catch (_: SecurityException) {
            locationStatus?.text = "위치 권한을 확인할 수 없어요. 다시 허용해 주세요."
        }
    }

    private fun renderCurrentLocation(location: Location, force: Boolean = false) {
        locationStatus?.text = "현재 위치를 지도에 표시했어요."
        val map = mapWebView ?: return
        val previous = lastRenderedLocation
        if (!force && previous != null && previous.distanceTo(location) < 75f && System.currentTimeMillis() - lastMapLoadAt < 30_000L) return
        val lat = location.latitude.coerceIn(-85.0, 85.0)
        val lon = location.longitude.coerceIn(-180.0, 180.0)
//        val latDelta = 0.006
//        val lonDelta = (0.008 / kotlin.math.cos(Math.toRadians(lat)).coerceAtLeast(0.15)).coerceAtMost(0.08)
//        val bbox = Uri.encode("${lon - lonDelta},${lat - latDelta},${lon + lonDelta},${lat + latDelta}")
//        val marker = Uri.encode("$lat,$lon")
//        map.loadUrl("https://maps.googleapis.com/maps/api/js?key=AIzaSyAOi5_rhtM-coFCSXEhYoN_v4Lo8upYzSI&callback=initMap?bbox=$bbox&layer=mapnik&marker=$marker")
        map.evaluateJavascript("updateMapLocation($lat, $lon)", null)
        lastRenderedLocation = Location(location)
        lastMapLoadAt = System.currentTimeMillis()
    }

    /** Gets one fresh location fix (used when saving a capsule), falling back to the last known one. */
    private fun fetchCurrentLocation(onResult: (Location?, String?) -> Unit) {
        val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
        val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        if (!fine && !coarse) {
            requestPermissions(
                arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION),
                LOCATION_PERMISSION_REQUEST
            )
            onResult(null, "캡슐 위치를 저장하려면 위치 권한이 필요해요. 허용한 뒤 다시 저장해 주세요.")
            return
        }
        val providers = buildList {
            if (fine && runCatching { locationManager.isProviderEnabled(LocationManager.GPS_PROVIDER) }.getOrDefault(false)) add(LocationManager.GPS_PROVIDER)
            if (runCatching { locationManager.isProviderEnabled(LocationManager.NETWORK_PROVIDER) }.getOrDefault(false)) add(LocationManager.NETWORK_PROVIDER)
        }
        if (providers.isEmpty()) {
            onResult(null, "위치 서비스를 켜면 캡슐 위치를 저장할 수 있어요.")
            return
        }
        val lastKnown = providers.mapNotNull { runCatching { locationManager.getLastKnownLocation(it) }.getOrNull() }
            .maxByOrNull { it.time }
        if (lastKnown != null && System.currentTimeMillis() - lastKnown.time < 60_000L) {
            currentLocation = lastKnown
            onResult(lastKnown, null)
            return
        }
        oneShotListener?.let { runCatching { locationManager.removeUpdates(it) } }
        val handler = android.os.Handler(Looper.getMainLooper())
        var done = false
        lateinit var listener: LocationListener
        fun finish(fix: Location?) {
            if (done) return
            done = true
            handler.removeCallbacksAndMessages(null)
            runCatching { locationManager.removeUpdates(listener) }
            if (oneShotListener === listener) oneShotListener = null
            val result = fix ?: lastKnown ?: currentLocation
            if (result != null) currentLocation = result
            onResult(result, if (result == null) "현재 위치를 확인할 수 없어요. 잠시 후 다시 시도해 주세요." else null)
        }
        listener = object : LocationListener {
            override fun onLocationChanged(location: Location) = finish(location)
            override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) = Unit
            override fun onProviderEnabled(provider: String) = Unit
            override fun onProviderDisabled(provider: String) = Unit
        }
        oneShotListener = listener
        try {
            providers.forEach { locationManager.requestLocationUpdates(it, 0L, 0f, listener, Looper.getMainLooper()) }
        } catch (_: SecurityException) {
            finish(null)
            return
        }
        handler.postDelayed({ finish(null) }, 10_000L)
    }

    private fun stopLocationUpdates() {
        if (locationUpdatesActive) {
            runCatching { locationManager.removeUpdates(locationListener)}
            locationUpdatesActive = false
        }
    }

    private fun navigationTint(): ColorStateList = ColorStateList(
        arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
        intArrayOf(getColor(R.color.spot_ink), getColor(R.color.spot_muted))
    )

    private fun compose() {
        page("compose", "미래에 보낼 기억", if (accounts.currentUser == null) "이 기기에 저장되는 체험용 캡슐입니다." else "친구와 공유할 캡슐을 만들 수 있어요.")
        val title = field("캡슐 제목 (최대 60자)", 60)
        val place = field("장소 이름 (최대 100자)", 100)
        val content = field("미래의 나에게 남길 이야기", 5000, true)
        val opensAt = Calendar.getInstance().apply { add(Calendar.DAY_OF_YEAR, 1) }
        val selected = label("열람 시간: ${dates.format(opensAt.time)}")
        button("열람 날짜와 시간 선택") {
            DatePickerDialog(this, { _, year, month, day ->
                val candidate = opensAt.clone() as Calendar
                candidate.set(year, month, day)
                TimePickerDialog(this, { _, hour, minute ->
                    candidate.set(Calendar.HOUR_OF_DAY, hour)
                    candidate.set(Calendar.MINUTE, minute)
                    candidate.set(Calendar.SECOND, 0)
                    candidate.set(Calendar.MILLISECOND, 0)
                    opensAt.timeInMillis = candidate.timeInMillis
                    selected.text = "열람 시간: ${dates.format(opensAt.time)}"
                }, opensAt.get(Calendar.HOUR_OF_DAY), opensAt.get(Calendar.MINUTE), true).show()
            }, opensAt.get(Calendar.YEAR), opensAt.get(Calendar.MONTH), opensAt.get(Calendar.DAY_OF_MONTH)).show()
        }
        selectedFriendIds.clear()
        var friendsReady = accounts.currentUser == null
        var saveButton: Button? = null
        var friendSelectButton: Button? = null
        var availableFriends = emptyList<Friend>()
        if (accounts.currentUser == null) {
            label("공개 범위: 나만 보기 (체험 캡슐은 이 기기에 저장됩니다.)")
        } else {
            val friendsStatus = label("친구 목록을 불러오는 중…")
            social.listFriends().addOnCompleteListener { task ->
                if (isFinishing || isDestroyed || screen != "compose") return@addOnCompleteListener
                friendsStatus.visibility = View.GONE
                if (task.isSuccessful) {
                    availableFriends = task.result
                    if (availableFriends.isEmpty()) label("친구 · 계정에서 닉네임으로 친구 요청을 보낼 수 있어요.")
                    friendsReady = true
                    saveButton?.isEnabled = true
                    friendSelectButton?.isEnabled = true
                } else {
                    label(accounts.errorMessage(task.exception))
                    friendsReady = true
                    saveButton?.isEnabled = true
                    friendSelectButton?.isEnabled = false
                }
            }
            friendSelectButton = button("친구 선택") {
                if (!friendsReady) {
                    Toast.makeText(this, "친구 목록을 불러오는 중이에요.", Toast.LENGTH_SHORT).show()
                    return@button
                }
                if (availableFriends.isEmpty()) {
                    AlertDialog.Builder(this)
                        .setTitle("공유할 친구가 없어요")
                        .setMessage("친구 탭에서 친구를 추가하면 캡슐을 함께 공유할 수 있어요.")
                        .setPositiveButton("확인", null)
                        .show()
                    return@button
                }
                val draftSelection = selectedFriendIds.toMutableSet()
                val names = availableFriends.map { it.nickname }.toTypedArray()
                val checked = availableFriends.map { it.uid in draftSelection }.toBooleanArray()
                AlertDialog.Builder(this)
                    .setTitle("공유할 친구 선택 (최대 8명)")
                    .setMultiChoiceItems(names, checked) { dialog, index, isChecked ->
                        val friendUid = availableFriends[index].uid
                        if (isChecked && draftSelection.size >= 8) {
                            (dialog as? AlertDialog)?.listView?.setItemChecked(index, false)
                            Toast.makeText(this, "캡슐 하나는 최대 8명과 공유할 수 있어요.", Toast.LENGTH_SHORT).show()
                        } else if (isChecked) draftSelection.add(friendUid) else draftSelection.remove(friendUid)
                    }
                    .setNegativeButton("취소", null)
                    .setPositiveButton("확인") { _, _ ->
                        selectedFriendIds.clear()
                        selectedFriendIds.addAll(draftSelection)
                        friendSelectButton?.text = if (selectedFriendIds.isEmpty()) "친구 선택" else "친구 선택 (${selectedFriendIds.size}명)"
                    }
                    .show()
            }.apply { isEnabled = false }
        }
        fun storeCapsule(lat: Double, lng: Double) {
            val titleValue = title.text.toString().trim()
            val placeValue = place.text.toString().trim()
            val contentValue = content.text.toString().trim()
            if (accounts.currentUser != null) {
                saveButton?.isEnabled = false
                capsuleStore.create(
                    titleValue,
                    placeValue,
                    contentValue,
                    opensAt.timeInMillis,
                    selectedFriendIds.toList(),
                    lat,
                    lng
                ).addOnCompleteListener { task ->
                    if (isFinishing || isDestroyed || screen != "compose") return@addOnCompleteListener
                    if (task.isSuccessful) capsuleList() else {
                        saveButton?.isEnabled = true
                        Toast.makeText(this, accounts.errorMessage(task.exception), Toast.LENGTH_LONG).show()
                    }
                }
            } else {
                val items = capsules()
                val newCapsule = JSONObject().apply {
                    put("title", titleValue)
                    put("place", placeValue)
                    put("content", contentValue)
                    put("opensAt", opensAt.timeInMillis)
                    put("lat", lat)
                    put("lng", lng)
                }
                items.put(newCapsule)
                prefs.edit().putString("capsules", items.toString()).apply()
                capsuleList()
            }
        }

        fun showLocationPreview(location: Location) {
            val lat = location.latitude
            val lng = location.longitude
            val accuracy = if (location.hasAccuracy()) location.accuracy.toDouble().coerceAtMost(500.0) else 0.0
            val container = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(22), dp(4), dp(22), 0)
            }
            container.addView(TextView(this).apply {
                text = "지도에 찍힌 핀이 지금 계신 위치예요.\n이 자리에 캡슐을 묻을까요?"
                textSize = 14f
                setTextColor(getColor(R.color.spot_muted))
            })
            val mapFrame = FrameLayout(this).apply {
                background = GradientDrawable().apply {
                    setColor(Color.WHITE)
                    setStroke(dp(1), getColor(R.color.spot_border))
                    cornerRadius = dp(14).toFloat()
                }
                clipToOutline = true
            }
            val mapPreview = WebView(this).apply {
                settings.javaScriptEnabled = true
                settings.domStorageEnabled = true
                setBackgroundColor(Color.WHITE)
                loadDataWithBaseURL("https://localhost", """
                    <!doctype html><html><head><meta name="viewport" content="width=device-width, initial-scale=1.0">
                    <style>html,body,#map{height:100%;margin:0;padding:0}</style>
                    <script>
                    function initMap(){
                      const point={lat:$lat,lng:$lng};
                      const map=new google.maps.Map(document.getElementById('map'),{center:point,zoom:17,disableDefaultUI:true,zoomControl:true,gestureHandling:'greedy'});
                      if ($accuracy > 0) {
                        new google.maps.Circle({map:map,center:point,radius:$accuracy,fillColor:'#3F6557',fillOpacity:0.12,strokeColor:'#3F6557',strokeOpacity:0.35,strokeWeight:1});
                      }
                      new google.maps.Marker({position:point,map:map,title:'캡슐을 묻을 위치',animation:google.maps.Animation.DROP});
                    }
                    </script><script async defer src="https://maps.googleapis.com/maps/api/js?key=AIzaSyC3a4FBTAdKaR9BMSVUd-UmpFBcNrrdUWg&callback=initMap"></script>
                    </head><body><div id="map"></div></body></html>
                """.trimIndent(), "text/html", "UTF-8", null)
            }
            mapFrame.addView(mapPreview, FrameLayout.LayoutParams(-1, -1))
            container.addView(mapFrame, LinearLayout.LayoutParams(-1, dp(320)).apply { topMargin = dp(12) })
            container.addView(TextView(this).apply {
                text = String.format(Locale.US, "위도 %.5f · 경도 %.5f", lat, lng)
                textSize = 12f
                setTextColor(getColor(R.color.spot_muted))
                setPadding(0, dp(8), 0, 0)
            })
            val locationDialog = AlertDialog.Builder(this)
                .setTitle("캡슐 위치 확인")
                .setView(container)
                .setNegativeButton("취소", null)
                .setPositiveButton("이 위치에 묻기", null)
                .create()
            locationDialog.setOnShowListener {
                locationDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                    locationDialog.dismiss()
                    AlertDialog.Builder(this)
                        .setTitle("캡슐을 저장할까요?")
                        .setMessage("한번 묻은 캡슐은 열람 시간이 될 때까지 수정하거나 삭제할 수 없어요.")
                        .setNegativeButton("돌아가기", null)
                        .setPositiveButton("확인") { _, _ -> storeCapsule(lat, lng) }
                        .show()
                }
            }
            locationDialog.setOnDismissListener {
                mapPreview.stopLoading()
                mapPreview.destroy()
            }
            locationDialog.show()
        }

        saveButton = button("캡슐 저장") {
            if (!friendsReady) {
                Toast.makeText(this, "친구 목록을 불러오는 중이에요.", Toast.LENGTH_SHORT).show()
                return@button
            }
            when {
                title.text.isBlank() -> title.error = "제목을 입력해 주세요."
                place.text.isBlank() -> place.error = "장소를 입력해 주세요."
                content.text.isBlank() -> content.error = "내용을 입력해 주세요."
                opensAt.timeInMillis <= System.currentTimeMillis() -> Toast.makeText(this, "미래 시간을 선택해 주세요.", Toast.LENGTH_SHORT).show()
                else -> {
                    saveButton?.isEnabled = false
                    saveButton?.text = "현재 위치 확인 중…"
                    fetchCurrentLocation { location, error ->
                        if (isFinishing || isDestroyed || screen != "compose") return@fetchCurrentLocation
                        saveButton?.isEnabled = true
                        saveButton?.text = "캡슐 저장"
                        if (location == null) {
                            Toast.makeText(this, error ?: "현재 위치를 확인할 수 없어요.", Toast.LENGTH_LONG).show()
                        } else {
                            showLocationPreview(location)
                        }
                    }
                }
            }
        }
        if (!friendsReady) saveButton?.isEnabled = false
    }

    private fun detail(item: JSONObject) {
        val remaining = item.getLong("opensAt") - System.currentTimeMillis()
        page("detail", if (remaining > 0) "아직 잠긴 기억" else item.getString("title"),
            "열람 시간: ${dates.format(item.getLong("opensAt"))}")
        if (remaining > 0) {
            val countdown = label("", 24)
            fun update(milliseconds: Long) {
                val seconds = (milliseconds + 999) / 1000
                countdown.text = "${seconds / 86400}일 ${seconds / 3600 % 24}시간 ${seconds / 60 % 60}분 ${seconds % 60}초 남음"
            }
            update(remaining)
            label("약속한 시간이 되면 내용을 확인할 수 있어요.")
            timer = object : CountDownTimer(remaining, 1000) {
                override fun onTick(millisUntilFinished: Long) = update(millisUntilFinished)
                override fun onFinish() = detail(item)
            }.start()
        } else {
            label(item.getString("place"), 20)
            label(item.getString("content"), 18)
        }
    }

    private fun friends() {
        selectedTab = R.id.nav_friends
        page("friends", "친구", "요청을 수락하면 서로의 친구 목록에 추가됩니다.")
        if (accounts.currentUser == null) {
            label("친구를 추가하려면 로그인해 주세요.")
            button("로그인 · 회원가입") { auth() }
            return
        }
        button("친구 요청") { promptFriendRequest() }
        button("받은 요청") { showIncomingRequests() }
        label("친구 목록", 21)

        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = GradientDrawable().apply {
                setColor(getColor(R.color.spot_surface))
                setStroke(dp(1), getColor(R.color.spot_border))
                cornerRadius = dp(14).toFloat()
            }
            clipToOutline = true
        }
        val list = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(14), dp(8), dp(14), dp(8))
        }
        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(list, ViewGroup.LayoutParams(-1, -2))
        }
        panel.addView(scroll, LinearLayout.LayoutParams(-1, -1))
        body.addView(panel, LinearLayout.LayoutParams(-1, dp(350)))

        fun listMessage(message: String) {
            list.removeAllViews()
            list.addView(TextView(this).apply {
                text = message
                textSize = 15f
                setTextColor(getColor(R.color.spot_muted))
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(20), dp(12), dp(20))
            }, LinearLayout.LayoutParams(-1, -1))
        }
        listMessage("친구 목록을 불러오는 중…")
        social.listFriends().addOnCompleteListener { task ->
            if (isFinishing || isDestroyed || screen != "friends") return@addOnCompleteListener
            if (!task.isSuccessful) {
                listMessage(accounts.errorMessage(task.exception))
                return@addOnCompleteListener
            }
            val friendItems = task.result
            if (friendItems.isEmpty()) {
                listMessage("수락한 친구가 여기에 표시됩니다.")
                return@addOnCompleteListener
            }
            list.removeAllViews()
            friendItems.forEachIndexed { index, friend ->
                val row = LinearLayout(this).apply {
                    orientation = LinearLayout.HORIZONTAL
                    gravity = Gravity.CENTER_VERTICAL
                    setPadding(dp(4), dp(3), dp(2), dp(3))
                }
                row.addView(TextView(this).apply {
                    text = friend.nickname
                    textSize = 17f
                    setTextColor(getColor(R.color.spot_ink))
                    gravity = Gravity.CENTER_VERTICAL
                }, LinearLayout.LayoutParams(0, dp(54), 1f))
                fun iconButton(icon: Int, description: String, action: () -> Unit) = ImageButton(this).apply {
                    setImageResource(icon)
                    imageTintList = ColorStateList.valueOf(getColor(R.color.spot_accent))
                    contentDescription = description
                    background = null
                    scaleType = ImageView.ScaleType.CENTER
                    setPadding(dp(10), dp(10), dp(10), dp(10))
                    setOnClickListener { action() }
                }
                row.addView(iconButton(
                    if (friend.favorite) R.drawable.ic_friend_star else R.drawable.ic_friend_star_outline,
                    if (friend.favorite) "즐겨찾기 해제" else "즐겨찾기 추가"
                ) {
                    social.setFavorite(friend.uid, !friend.favorite).addOnCompleteListener { update ->
                        if (update.isSuccessful) friends()
                        else Toast.makeText(this, accounts.errorMessage(update.exception), Toast.LENGTH_LONG).show()
                    }
                }, LinearLayout.LayoutParams(dp(46), dp(46)))
                row.addView(iconButton(R.drawable.ic_friend_delete, "친구 삭제") {
                    AlertDialog.Builder(this)
                        .setTitle("친구 삭제")
                        .setMessage(friend.nickname + "님을 친구 목록에서 삭제할까요?")
                        .setNegativeButton("취소", null)
                        .setPositiveButton("삭제") { _, _ ->
                            social.removeFriend(friend.uid).addOnCompleteListener { removal ->
                                if (removal.isSuccessful) friends()
                                else Toast.makeText(this, accounts.errorMessage(removal.exception), Toast.LENGTH_LONG).show()
                            }
                        }.show()
                }, LinearLayout.LayoutParams(dp(46), dp(46)))
                list.addView(row, LinearLayout.LayoutParams(-1, dp(56)))
                if (index < friendItems.lastIndex) {
                    list.addView(View(this).apply { setBackgroundColor(getColor(R.color.spot_border)) },
                        LinearLayout.LayoutParams(-1, dp(1)))
                }
            }
        }
    }

    private fun showIncomingRequests() {
        val rows = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(4), dp(4), dp(4), dp(4))
        }
        val scroll = ScrollView(this).apply { addView(rows, ViewGroup.LayoutParams(-1, -2)) }
        val dialog = AlertDialog.Builder(this)
            .setTitle("받은 친구 요청")
            .setView(scroll)
            .setNegativeButton("닫기", null)
            .create()
        fun message(text: String) {
            rows.removeAllViews()
            rows.addView(TextView(this).apply {
                this.text = text
                textSize = 15f
                setTextColor(getColor(R.color.spot_muted))
                gravity = Gravity.CENTER
                setPadding(dp(12), dp(28), dp(12), dp(28))
            }, LinearLayout.LayoutParams(-1, -2))
        }
        message("요청 목록을 불러오는 중…")
        dialog.show()
        social.incomingRequests().addOnCompleteListener { task ->
            if (isFinishing || isDestroyed || !dialog.isShowing) return@addOnCompleteListener
            rows.removeAllViews()
            if (!task.isSuccessful) {
                message(accounts.errorMessage(task.exception))
            } else if (task.result.isEmpty()) {
                message("새 친구 요청이 없어요.")
            } else {
                task.result.forEach { request ->
                    val row = LinearLayout(this).apply {
                        orientation = LinearLayout.HORIZONTAL
                        gravity = Gravity.CENTER_VERTICAL
                        setPadding(dp(4), dp(8), dp(4), dp(8))
                    }
                    row.addView(TextView(this).apply {
                        text = request.fromNickname
                        textSize = 16f
                        // The dialog background follows light/dark mode, so use the matching text color.
                        setTextColor(com.google.android.material.color.MaterialColors.getColor(this, com.google.android.material.R.attr.colorOnSurface))
                        gravity = Gravity.CENTER_VERTICAL
                    }, LinearLayout.LayoutParams(0, dp(48), 1f))
                    fun actionButton(title: String, action: () -> Unit) = com.google.android.material.button.MaterialButton(this).apply {
                        text = title
                        isAllCaps = false
                        insetTop = 0
                        insetBottom = 0
                        setOnClickListener { action() }
                    }
                    row.addView(actionButton("수락") {
                        social.acceptRequest(request).addOnCompleteListener { result ->
                            if (result.isSuccessful) { dialog.dismiss(); friends() }
                            else Toast.makeText(this, accounts.errorMessage(result.exception), Toast.LENGTH_LONG).show()
                        }
                    }, LinearLayout.LayoutParams(-2, dp(42)))
                    row.addView(actionButton("거절") {
                        social.rejectRequest(request).addOnCompleteListener { result ->
                            if (result.isSuccessful) { dialog.dismiss(); friends() }
                            else Toast.makeText(this, accounts.errorMessage(result.exception), Toast.LENGTH_LONG).show()
                        }
                    }, LinearLayout.LayoutParams(-2, dp(42)))
                    rows.addView(row, LinearLayout.LayoutParams(-1, -2))
                }
            }
        }
    }

    private fun settings() {
        selectedTab = R.id.nav_settings
        page("settings", "설정", "")
        label("계정", 21)
        if (accounts.currentUser != null) {
            label("닉네임 · ${accounts.nickname}")
        } else {
            button("로그인 · 회원가입") { auth() }
        }
        label("앱 설정", 21)
        val locationAllowed = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
        label(if (locationAllowed) "위치 권한 · 허용됨" else "위치 권한 · 허용되지 않음")
        button("위치 권한 설정 열기") {
            startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName")))
        }
        label("위치 권한은 지도 표시와 캡슐 위치 저장에 사용됩니다. 지도를 불러올 때 현재 좌표가 Google 지도로 전송됩니다.", 14)
        label("캡슐은 열람 시간과 공유 대상에 따라 Firestore에서 관리됩니다.", 14)
        if (accounts.currentUser != null) {
            // Spacer pushes the logout button to the bottom of the screen.
            body.addView(View(this), LinearLayout.LayoutParams(-1, 0, 1f))
            button("로그아웃") {
                accounts.signOut()
                selectedTab = R.id.nav_map
                auth()
            }.apply {
                setTextColor(getColor(R.color.spot_danger))
                (layoutParams as LinearLayout.LayoutParams).topMargin = dp(16)
            }
        }
    }

    private fun promptFriendRequest() {
        val input = EditText(this).apply {
            hint = "친구 닉네임"
            maxLines = 1
        }
        val dialog = AlertDialog.Builder(this)
            .setTitle("닉네임으로 친구 요청")
            .setMessage("상대 닉네임을 입력하면 친구 요청을 보냅니다.")
            .setView(input)
            .setNegativeButton("취소", null)
            .setPositiveButton("요청 보내기", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val nickname = input.text.toString().trim()
                if (nickname.isBlank()) {
                    input.error = "닉네임을 입력해 주세요."
                    return@setOnClickListener
                }
                dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled = false
                social.sendFriendRequest(nickname).addOnCompleteListener { task ->
                    if (isFinishing || isDestroyed) return@addOnCompleteListener
                    dialog.dismiss()
                    if (task.isSuccessful) {
                        Toast.makeText(this, "${task.result.nickname}님에게 친구 요청을 보냈어요.", Toast.LENGTH_SHORT).show()
                        friends()
                    } else {
                        Toast.makeText(this, accounts.errorMessage(task.exception), Toast.LENGTH_LONG).show()
                    }
                }
            }
        }
        dialog.show()
    }

    private fun renderLocalCapsules(container: LinearLayout) {
        val items = capsules()
        val now = System.currentTimeMillis()
        val cards = (0 until items.length()).map { index ->
            val item = items.getJSONObject(index)
            val opensAt = item.getLong("opensAt")
            CapsuleCard(
                title = item.getString("title"),
                owner = null,
                place = item.optString("place"),
                opensAt = opensAt,
                open = { detail(item) },
                delete = if (opensAt <= now) {
                    {
                        confirmCapsuleDelete("'${item.getString("title")}' 캡슐을 삭제할까요?\n삭제한 캡슐은 되돌릴 수 없어요.") {
                            val current = capsules()
                            val kept = JSONArray()
                            for (i in 0 until current.length()) if (i != index) kept.put(current.get(i))
                            prefs.edit().putString("capsules", kept.toString()).apply()
                            capsuleList()
                        }
                    }
                } else null
            )
        }
        renderCapsuleCards(container, cards)
    }

    private fun renderCloudCapsules(container: LinearLayout, items: List<SharedCapsule>) {
        val now = System.currentTimeMillis()
        val cards = items.map { item ->
            val own = item.ownerUid == accounts.currentUser?.uid
            CapsuleCard(
                title = item.title,
                owner = if (own) null else item.ownerNickname,
                place = item.place.ifBlank { if (own) "" else "열람 시간이 되면 공개돼요" },
                opensAt = item.opensAtMillis,
                open = {
                    val title = if (own) item.title else "${item.ownerNickname}님의 캡슐 · ${item.title}"
                    detail(JSONObject().put("title", title).put("place", item.place)
                        .put("content", item.content).put("opensAt", item.opensAtMillis))
                },
                delete = if (item.opensAtMillis <= now) {
                    {
                        val message = if (own) "'${item.title}' 캡슐을 삭제할까요?\n공유한 친구의 목록에서도 사라지며 되돌릴 수 없어요."
                        else "'${item.title}' 캡슐을 내 목록에서 삭제할까요?"
                        confirmCapsuleDelete(message) {
                            capsuleStore.delete(item).addOnCompleteListener { task ->
                                if (isFinishing || isDestroyed) return@addOnCompleteListener
                                if (task.isSuccessful) {
                                    Toast.makeText(this, "캡슐을 삭제했어요.", Toast.LENGTH_SHORT).show()
                                    if (screen == "capsules") capsuleList()
                                } else {
                                    Toast.makeText(this, accounts.errorMessage(task.exception), Toast.LENGTH_LONG).show()
                                }
                            }
                        }
                    }
                } else null
            )
        }
        renderCapsuleCards(container, cards)
    }

    private fun capsules() = JSONArray(prefs.getString("capsules", "[]") ?: "[]")
    private fun label(value: String, size: Int = 16): TextView = TextView(this).apply {
        text = value
        textSize = size.toFloat()
        setTextColor(getColor(if (size <= 14) R.color.spot_muted else R.color.spot_ink))
        setPadding(0, dp(7), 0, dp(7))
        body.addView(this)
    }
    private fun button(value: String, action: () -> Unit) = com.google.android.material.button.MaterialButton(
        this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle
    ).apply {
        text = value
        isAllCaps = false
        minHeight = dp(50)
        cornerRadius = dp(12)
        strokeColor = ColorStateList.valueOf(getColor(R.color.spot_border))
        setTextColor(getColor(R.color.spot_ink))
        setOnClickListener { action() }
        body.addView(this, LinearLayout.LayoutParams(-1, -2).apply { bottomMargin = dp(7) })
    }
    private fun field(hintText: String, limit: Int, multiline: Boolean = false) = EditText(this).apply {
        hint = hintText
        // Keep the guide text gray and what the user types black.
        setHintTextColor(getColor(R.color.spot_muted))
        setTextColor(getColor(R.color.black))
        inputType = android.text.InputType.TYPE_CLASS_TEXT or
            (if (multiline) android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE else android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES)
        minLines = if (multiline) 4 else 1
        filters = arrayOf(android.text.InputFilter.LengthFilter(limit))
        body.addView(this, LinearLayout.LayoutParams(-1, -2))
    }
    private fun dp(value: Int) = (value * resources.displayMetrics.density).toInt()
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == LOCATION_PERMISSION_REQUEST) {
            val fine = checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED
            val coarse = checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
            if (fine || coarse) startLocationUpdates(fine)
            else locationStatus?.text = "위치 권한이 꺼져 있어요. 설정에서 허용하면 현재 위치를 볼 수 있어요."
        }
    }
    override fun onPause() {
        stopLocationUpdates()
        super.onPause()
    }
    override fun onResume() {
        super.onResume()
        if (screen == "map" && mapWebView != null) startLocationUpdates()
    }
    override fun onDestroy() {
        stopLocationUpdates()
        oneShotListener?.let { runCatching { locationManager.removeUpdates(it) } }
        oneShotListener = null
        mapWebView?.apply { stopLoading(); destroy() }
        mapWebView = null
        timer?.cancel()
        super.onDestroy()
    }

    companion object {
        private const val LOCATION_PERMISSION_REQUEST = 501
    }
}
