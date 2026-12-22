# ABİ IPTV Premium 2.0.0

Android telefon ve Android TV için Jetpack Compose tabanlı premium koyu/şampanya-altın arayüz.

## Özellikler
- Ana sayfa, Canlı TV, Kütüphane ve Ayarlar ekranları
- M3U/M3U8 URL yükleme ve cihazdan M3U dosyası seçme
- HLS oynatımı için AndroidX Media3 ExoPlayer + HLS modülü
- Kanal arama, kategori filtreleme ve favoriler (cihazda saklanır)
- CH+ / CH− ekran kontrolleri
- Ağ bağlantısı zaman aşımı ve HTTP hata kontrolü
- Oynatıcı hata mesajları
- GitHub Actions ile debug APK derleme ve artifact yükleme

## APK oluşturma
GitHub deposunda proje kökünü bu klasördeki dosyalarla değiştirin. `main` dalına commit edin veya Actions sekmesinden `ABİ IPTV APK Build` iş akışını manuel çalıştırın. Başarılı çalıştırmanın özetindeki Artifacts bölümünden `ABI-IPTV-Premium-APK` ZIP'ini indirin. İçinde `app-debug.apk` bulunur.

## Dürüst kapsam notları
- EPG/XMLTV program çizelgesi henüz entegre değildir; uygulama bunu tamamlanmış gibi göstermez.
- Yayınların açılması URL'nin geçerliliğine, sağlayıcının erişim kurallarına, codec ve ağ koşullarına bağlıdır.
- Bu kaynak paketi imzalı Play Store APK'si değildir; GitHub Actions debug APK üretir.
- Gerçek cihaz/Android TV testleri yapılmadan her kumanda ve yayın kaynağı için tam uyumluluk garantisi verilmez.
