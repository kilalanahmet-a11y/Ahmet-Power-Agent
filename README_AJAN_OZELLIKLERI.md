# Browser by Agent Ahmet — Ahmet Power Agent

## Temel Özellikler
1. **İlk Ekran (Hizmet Şartları & Gizlilik Politikası):** Sahte dış sitelere yönlendirme yapmaz; Hizmet Şartları, Gizlilik Politikası ve Kurumsal Bilgi sayfalarını doğrudan uygulamanın kendi dahili tarayıcısında (yerleşik HTML olarak) açar.
2. **14 Adet Gemini API Anahtarı & Akıllı Görev/Çeviri Paylaşımı:**
   - 2 veya daha fazla anahtar girildiğinde ilk `N-1` anahtar ajan ve sohbet görevleri için, son 1 anahtar ise **yapay zeka destekli sayfa çevirisi** için ayrılır (ör. 3 anahtar -> 2 ajan + 1 çeviri; 4 anahtar -> 3 ajan + 1 çeviri).
   - Tek anahtar girildiğinde hem ajan hem çeviri için aynı anahtar kullanılır.
3. **Paylaşımlı Kontrol:**
   - `"Al şu kontrolü bakayım"` -> Ajan tarayıcı kontrolünü devralır.
   - `"Ulan ver bakalım şu kontrolü bana"` -> Ajan durur, kullanıcı siteyi doğrudan kontrol eder.
4. **Çift Mod & Sadece Site Açma:** Günlük sohbet edebilir, yalnızca "siteyi aç" dendiğinde sadece siteyi açar, ya da tam otonom tarayıcı görevleri yürütebilir.
5. **Güvenlik Devri & Açıklama:** Basit CAPTCHA'ları geçebilir; ancak şifre ve API anahtarı alanlarında *"Al bakalım burayı sana devrediyorum"* diyerek durur ve güvenlik nedenini kullanıcıya açıklar.
