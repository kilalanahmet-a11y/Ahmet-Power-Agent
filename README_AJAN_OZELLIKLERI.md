# Browser by Agent Ahmet — v2.9

## v2.9 Yenilikleri
1. **Varsayılan Kontrol Kullanıcıdadır:** Site açıldığında ajan otomatik olarak kontrolü ele geçirmez; klavyeyle e-posta veya metin yazdığında arka planda hiçbir işlem kutuyu temizlemez.
2. **Sadece İsteneni Yap ve Dur:** Ajan, "şu siteye git ve şu butona bas" gibi bir komutta yalnızca istenen adımı uygular ve hemen durup (`done`) kontrolü kullanıcıya bırakır; istenmeyen kayıt/giriş sayfalarına kendi başına ilerlemez.
3. **Klavye & Odak Koruması:** `WebView` odak yönetimi (`commandInput.clearFocus()`, `webView.requestFocus()`) ve tam `configChanges` desteğiyle Google giriş/kayıt sayfalarında klavye açılıp kapandığında yazılan e-posta silinmez.
4. **Kalıcı Hafıza & Tam Yetki:** Aktif URL, çerezler, sohbet ve adım geçmişi korunur; kod yazma, GitHub Pages, kullanıcı adı ve e-posta işlemleri doğrudan yapılır, yalnızca şifre ve API anahtarı alanlarında kullanıcıya devredilir.
