# Arama Kaydı v1.1 (Xiaomi 13T · HyperOS 3 · root)

APK: `AramaKaydi-v1.1.apk` (kopyası: ~/Desktop/AramaKaydi-v1.1.apk)

## v1.1 — ses çıkmıyordu, düzeltildi
v1.0'da MP3 kodlayıcıya 16-bit PCM örnekleri 32-bit ölçeğe kaydırılmadan (`<< 16`) veriliyordu;
jump3r/LAME bu yüzden tüm kayıtları ~-91 dB (sessiz) kodluyordu. `Mp3.java` içinde örnekler artık
`<< 16` ile ölçekleniyor; 8k/16k/44.1k/48k hızlarında 32/64/96/128 kbps çıktılar doğrulandı
(FFmpeg volumedetect: giriş -14.2 dB → MP3 -14.8…-15.0 dB). Eski v1.0 MP3'leri sessizdir; yeni
kayıtlar v1.1 ile sesli çıkar. (WAV kaynağı MP3'e çevrildikten sonra silindiği için eski kayıtlar
geri getirilemez.)

## Kurulum (telefonda)
1. APK'yı telefona at ve kur (bilinmeyen kaynak izni ver). v1.0 üzerine güncelleme olarak kurulur.
2. Uygulamayı aç → izin pencerelerini onayla → Magisk/KernelSU "superuser izni" isteğine **İzin Ver** de.
3. "Kur & Root İzin Ver" butonuna bas (bir kez). Bu şunları yapar:
   - tüm izinleri pm grant ile verir, MIUI AUTO_START / arka plan appops'larını açar, pil optimizasyonundan muaf tutar
   - /data/local/tmp/xcr_wd.sh watchdog'unu ve /data/adb/service.d/xiaomi_callrec.sh (boot'ta otomatik başlatma) dosyasını yazar
   - servisi başlatır
4. "Test Kaydı Başlat" ile dene → kayıt Recordings/CallRecorder/Test Kaydı.mp3 olarak düşer.

## Nasıl çalışır
- Çağrı algılama: TelephonyCallback + PHONE_STATE broadcast + AudioManager mode poller (üçü birden).
- Kayıt: root kabuğunda `app_process` ile çalışan `RootRec` sınıfı → AudioRecord(AudioSource.VOICE_CALL) → iki yön (karşı taraf + sen), **anons yok, bip yok**.
- Root yoksa/başarısızsa yedek: uygulama içi AudioRecord (VOICE_COMMUNICATION → MIC).
- Arama bitince WAV → saf Java LAME (jump3r) ile MP3 (64 kbps mono 16 kHz) → MediaStore'a eklenir.
- İsim: CallLog CACHED_NAME → Rehber (PhoneLookup) → numara → "Bilinmeyen Numara". Aynı isim varsa "Murat Parla (2).mp3".
- Servis: foreground specialUse + START_STICKY + wake lock + root watchdog (15 sn) + Magisk service.d boot script'i.

## Ayarlar (uygulama içi)
- Ses kaynağı: VOICE_CALL (önerilen, root) / VOICE_COMMUNICATION / MIC / VOICE_RECOGNITION / UPLINK / DOWNLOAD / UNPROCESSED
- Örnekleme: 16000 / 44100 / 48000 / 8000 Hz, MP3 kalite: 64/96/128/32 kbps
- Root yardımcı modu ve watchdog açma/kapama

## Yeniden derleme
```bash
./build.sh   # SDK 36 build-tools 36.0.0, android.jar, dl/jump3r.jar gerekir
```
