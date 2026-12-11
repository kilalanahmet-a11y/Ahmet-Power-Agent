# Browser by Agent Ahmet — v2.8

## v2.8 Yenilikleri
1. **Kalıcı Hafıza ve Oturum Koruması:** Son gezilen URL, çerezler (`CookieManager.flush()`), sohbet geçmişi (son 60 mesaj) ve ajan adım geçmişi (son 40 adım) kalıcı olarak saklanır. Sayfa yenilemede veya uygulamaya geri dönüldüğünde ajan bulunduğu aşamayı ve siteyi unutmaz.
2. **Genişletilmiş Ajan Yetkisi (Kod, GitHub Pages, Kullanıcı Adı & E-posta):** Kod yazma, GitHub / GitHub Pages'e gitme ve yayınlama, form doldurma, kullanıcı adı ve e-posta girme işlemleri hassas sayılmaz; ajan bunları doğrudan yapar.
3. **Kesin Güvenlik Sınırı:** Yalnızca şifre (`password`) ve API anahtarı alanlarında durur, *"Al bakalım burayı sana devrediyorum"* diyerek güvenlik nedenini açıklar; kullanıcı şifreyi girip *"Al şu kontrolü bakayım"* dediğinde kaldığı aşamadan devam eder.
4. **Akıllı Anahtar Paylaşımı & Çeviri:** 2+ anahtar girildiğinde ilk `N-1` anahtar ajan/sohbet görevlerine, son 1 anahtar yapay zeka sayfa çevirisine ayrılır.
5. **Dahili Hukuki Sayfalar & Geri/Yenile:** İlk ekrandaki Hizmet Şartları ve Gizlilik Politikası dahili tarayıcıda açılır; tarayıcıda Geri (`←`) ve Yenile (`↻`) kontrolleri bulunur.
