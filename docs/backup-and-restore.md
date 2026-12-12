# MERSİGO veri yedekleme ve geri yükleme planı

> Durum: Hazırlık dokümanı. Bu dosya yedek oluşturmaz, Firebase ayarlarını değiştirmez ve canlı veriye erişmez.

## Koruma sınırları

- Sürücü uygulamasının telefonda çalışan V11 sürümüne, yolcu APK'sına ve APK imzalama anahtarlarına dokunulmaz.
- Firebase canlı projesinde bu dal üzerinden dağıtım yapılmaz.
- Yedek dosyaları Git deposuna, APK içine veya herkese açık GitHub Actions artifact'larına konulmaz.
- Yedeklere erişim yalnızca yetkili yetişkin proje/hesap sorumlularıyla sınırlandırılır.
- Geri yükleme, önce ayrı bir test Firebase projesinde denenir; canlı verinin üzerine yazma ayrıca onay ve kontrollü bakım planı gerektirir.

## Yedek kapsamı

| Kaynak | Korunacak içerik | Ayrı işlem |
|---|---|---|
| Cloud Firestore | users, drivers, rideRequests, rideContacts ve diğer koleksiyonlar | Firestore export/backup |
| Realtime Database | presence, publicDriverLocations ve diğer RTDB düğümleri | RTDB export |
| Storage | Varsa profil fotoğrafları ve yüklenen dosyalar | Storage nesne yedeklemesi |
| Kaynak kod | Uygulama ve Firebase yapılandırması | GitHub sürüm geçmişi |

Firestore yedeği Realtime Database veya Storage dosyalarını otomatik olarak kapsamaz.

## Etkinleştirmeden önce zorunlu kontroller

1. Hesap sahibi Firebase projesinin faturalandırma planını ve yedekleme maliyetini doğrular. Firestore zamanlanmış yedekleri için Blaze/faturalandırma gerekir.
2. Firestore veritabanı konumu `europe-west3` ile uyumlu, erişimi kısıtlı bir yedekleme hedefi belirlenir.
3. Saklama süresi, günlük/haftalık sıklık, tahmini veri hacmi ve geri yükleme hedefi yazılı olarak kararlaştırılır.
4. Yedekleme kimliği en az ayrıcalıkla yetkilendirilir. Uzun ömürlü servis hesabı JSON anahtarı depoya veya GitHub sırrına eklenmez; desteklenen durumda Workload Identity Federation tercih edilir.
5. RTDB ve Storage için ayrı yedekleme yöntemi ve saklama politikası belirlenir.

## İşletim kontrol listesi

- [ ] Firestore zamanlanmış yedekleme etkin ve son başarılı yedek tarihi doğrulandı.
- [ ] RTDB dışa aktarımı ayrı olarak yapıldı ve dosyanın okunabilirliği kontrol edildi.
- [ ] Storage kullanılıyorsa dosya yedeği ve nesne sayısı kontrol edildi.
- [ ] Yedekler uygulama deposundan ayrı, özel erişimli hedefte tutuluyor.
- [ ] Başarısız yedekler için uyarı/izleme tanımlandı.
- [ ] Geri yükleme testi ayrı test projesinde başarıyla tamamlandı.
- [ ] Son test tarihi ve sorumlu kişi kaydedildi.

## Geri yükleme ilkesi

Canlı projeye geri yükleme doğrudan yapılmaz. Önce yedek bütünlüğü doğrulanır, ardından ayrı test projesine geri yüklenir ve koleksiyon/düğüm sayıları örnek kayıtlarla karşılaştırılır. Canlı geri yükleme veri kaybına yol açabileceğinden yalnızca hesap sahibi/yetkili yetişkinin açık onayı ve geri dönüş planıyla yapılır.

## Mevcut durum

Bu dokümanın eklenmesi otomatik yedeklemeyi etkinleştirmez. Firebase Console/Google Cloud tarafındaki gerçek yedekleme durumu ayrıca hesap sahibi tarafından salt okunur biçimde doğrulanmalıdır. GitHub deposunda yedekleme dosyası saklanmaz.
