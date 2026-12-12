# MERSİGO ödeme akışı ve entegrasyon tasarımı

Durum: Kullanıcı tarafından onaylanmış tasarım; canlı tahsilat/transfer entegrasyonu değildir.

## 1. Onaylanan iş kuralları

- Kartla ödeme: Yolcudan kart tahsilatı MERSİGO'nun yetkili ödeme kuruluşu/pazaryeri altyapısı üzerinden alınır. Sürücü hak edişi günlük mutabakat sonrasında sürücünün doğrulanmış banka hesabına aktarılır.
- Nakit ödeme: Yolcu ücreti doğrudan sürücüye verir. Yolculuk MERSİGO'da nakit olarak kaydedilir. MERSİGO'nun komisyon alacağı sürücü hesabında takip edilir.
- Platform komisyonu: Yolculuk brüt ücretinin %15'i.
- Komisyon KDV'si: Komisyona ayrıca hesaplanır; gerçek oran ve fatura/mahsup yöntemi mali müşavir ve ödeme kuruluşuyla doğrulanmadan sabitlenmez. %20 yalnızca test örneğidir.
- Promosyon: Yolcu ödemesini azaltır; promosyon maliyeti MERSİGO'ya aittir ve sürücü hak edişinden düşülmez.
- İade, iptal, ters ibraz, ödeme kuruluşu ücretleri ve düzeltmeler ayrı muhasebe hareketleri olarak izlenir.

## 2. Akışlar

### Kart
1. Yolcu uygulamada kartla ödemeyi seçer.
2. Sunucu, tamamlanmış yolculuk ve ücret tutarını doğrular; istemciden gelen komisyon/hak ediş hesabına güvenmez.
3. Yetkili ödeme kuruluşu kart tahsilatını gerçekleştirir.
4. İmzalı webhook sunucuda doğrulanır; ödeme durumu idempotent biçimde güncellenir.
5. Yolculuk, ödeme kuruluşu işlem kimliğiyle eşleştirilir.
6. Sürücüye ait hak ediş günlük mutabakata girer ve ödeme kuruluşunun desteklediği yasal pazaryeri/alt üye işyeri yöntemiyle doğrulanmış IBAN'a ödenir.
7. Başarısız veya bekleyen transferler izlenir; aynı hak ediş iki kez ödenmez.

### Nakit
1. Yolcu nakit ödemeyi seçer ve ücreti doğrudan sürücüye verir.
2. Tamamlanan yolculukta ödeme yöntemi `cash` ve durum `collected_by_driver` olarak sunucu tarafından kaydedilir.
3. %15 komisyon, sürücüden tahsil edilecek platform alacağı olarak deftere yazılır.
4. Nakit komisyonun tahsil şekli ayrıca onaylanıp sözleşmeye bağlanır. Sürücü hak edişinden otomatik kesinti varsayılmaz.

## 3. Promosyonlu nakit yolculukta mahsuplaşma

Promosyon MERSİGO tarafından finanse edildiği için sürücünün hak edişinden düşülmez. Örnek: 300 TL brüt yolculuk, 50 TL promosyon, %15 komisyon.

- Yolcu sürücüye 250 TL nakit verir.
- Sürücü komisyon alacağı: 45 TL.
- MERSİGO'nun sürücüye promosyon desteği: 50 TL.
- Ön mahsuplaşma: 45 - 50 = -5 TL. Eksi tutar, MERSİGO'nun sürücüye 5 TL borçlu olduğunu gösterir.

Promosyonsuz 300 TL nakit yolculukta sürücü 300 TL tahsil eder ve 45 TL komisyon MERSİGO'ya borç olarak izlenir. KDV/fatura ve tahsil yöntemi ayrıca mali müşavirle netleştirilir. Bu örnek hesaplama muhasebe veya hukuki görüş değildir.

## 4. Hesaplama kodu

`functions/payment-calculator.js` yalnızca önizleme üretir:

- Kartta: yolcudan kartla tahsil edilecek tutar, MERSİGO promosyon finansmanı ve sürücüye öngörülen hak ediş aktarımı ayrı alanlardır.
- Nakit: sürücünün yolcudan tahsil ettiği nakit, MERSİGO'nun promosyon desteği ve sürücünün komisyon borcu ayrı gösterilir. `cashNetDueFromDriver` pozitifse sürücü MERSİGO'ya borçludur; negatifse MERSİGO sürücüye borçludur.
- `moneyMovementEnabled` her zaman `false`; kod para tahsil etmez veya göndermez.

## 5. Önerilen kayıt ayrımı

Yolculuk belgesi operasyonel kalır. Ödeme ve muhasebe kayıtları ayrı koleksiyonlarda tutulur:

- `ridePayments/{rideId}`: rideId, customerId, driverId, method (`card`/`cash`), currency, grossFare, promotionAmount, passengerPayable, commissionRate, commissionAmount, vatRate, vatAmount, driverEarning, paymentStatus, provider, providerPaymentId, createdAt, updatedAt.
- `driverPayouts/{payoutId}`: driverId, periodStart, periodEnd, amount, currency, status, providerTransferId, createdAt, settledAt.
- `paymentLedger/{entryId}`: değiştirilemez hareket kaydı; rideId, driverId, type, debit/credit yönü, amount, currency, reference, createdAt. Düzeltme için eski kayıt değiştirilmez; ters kayıt ve yeni kayıt oluşturulur.

Bu alanlar tasarım önerisidir; mevcut Firestore şemasına henüz eklenmemiştir. Belgelerde gerçek kart numarası/CVV tutulmaz. Sürücü IBAN'ı mümkünse ödeme kuruluşunun güvenli KYC/alt üye işyeri akışında saklanır; uygulama veritabanında açık metin tutulmaz.

## 6. Durumlar

- Kart tahsilatı: `created` → `requires_action` (gerekiyorsa) → `paid` veya `failed`; sonradan `partially_refunded` / `refunded` / `disputed`.
- Nakit: `collected_by_driver`; komisyon alacağı ayrı `commission_due` / `commission_settled` durumuyla izlenir.
- Sürücü aktarımı: `pending` → `processing` → `paid` veya `failed`.

Durum geçişleri yalnızca güvenilir sunucu/ödeme kuruluşu bildirimiyle yapılır. İstemci doğrudan `paid` veya aktarımın ödendiğini yazamaz.

## 7. Güvenlik ve uygulama sırası

1. TCMB'nin güncel listesinde faal ve gerekli faaliyet izinlerine sahip kuruluşlar arasından, kart tahsilatı ve sürücüye ödeme aktarımını sözleşmeyle destekleyen sağlayıcı seçilir. Her kuruluşun izin kapsamı aynı değildir.
2. Sürücü kimlik/KYC ve IBAN doğrulama süreci ödeme kuruluşunda tamamlanır.
3. Sunucu tarafı ödeme başlatma, imzalı webhook doğrulama, idempotency ve mutabakat geliştirilir.
4. Firestore kuralları; istemcilerin ödeme kayıtlarını değiştirmesini engelleyecek biçimde ayrıca test edilir. Sunucu erişimi en az ayrıcalıkla sınırlandırılır.
5. Kart ve nakit akışları test ortamında; başarılı/başarısız ödeme, yinelenen webhook, iptal, iade, ters ibraz, başarısız sürücü aktarımı ve günlük mutabakat senaryolarıyla doğrulanır.
6. Mali müşavir ve ödeme kuruluşu; taşıma bedelinin belgelendirilmesi, platform komisyon faturası, KDV, promosyon, nakit komisyon alacağı, ödeme kuruluşu ücretleri ve aktarım takvimini yazılı teyit eder.
7. Ayrı kullanıcı onayı olmadan canlıya geçilmez, Firebase kuralları deploy edilmez, ana dala birleştirme yapılmaz ve APK yayımlanmaz.

## 8. Mevcut kod tabanına ilişkin gözlem

İncelenen geliştirme dalında yolculuklar `rideRequests` koleksiyonunda `status: completed` durumuna ulaşabiliyor. Mevcut `firestore.rules` ödeme alanlarını kabul etmiyor ve yolculuk alanlarını açık listeyle sınırlandırıyor. Bu nedenle ödeme alanları doğrudan mevcut yolculuk belgesine eklenmemeli; ayrı sunucu kontrollü ödeme kayıtlarıyla ilerlenmeli. `functions/index.js` içinde henüz ödeme webhook'u veya ödeme kuruluşu entegrasyonu bulunmuyor.

## 9. Canlıya geçiş ön koşulları

- Ödeme kuruluşu ve pazaryeri modeli yazılı olarak onaylanmış olmalı.
- Sürücü KYC ve IBAN doğrulaması tamamlanmalı.
- Komisyon, KDV, fatura, promosyon ve nakit alacağı muhasebe yöntemi kesinleşmeli.
- Güvenlik, webhook imza doğrulaması, idempotency, günlük mutabakat ve iade testleri geçmeli.
- Ayrı kullanıcı onayıyla canlı entegrasyon ve dağıtım yapılmalı.


## 10. Sunucu tarafı kayıt altyapısı (geliştirme dalı)

Bu aşamada aşağıdaki kodlar eklendi; henüz Firebase'e dağıtılmadı:

- `functions/payment-ledger.js`: tamamlanmış yolculuk için kayıt ve değiştirilemez defter hareketlerini oluşturur; yalnızca hesaplama kaydıdır.
- `createRidePaymentLedgerOnCompletion`: `rideRequests/{rideId}` durumu tamamlandı olduğunda çalışır. Kayıt oluşturmak için ayrıca `paymentMethod`, güvenilir biçimde onaylanmış `finalFare` ve isteğe bağlı `promotionAmount` alanları bulunmalıdır. Yalnızca `estimatedFare` varsa kayıt oluşturmaz.
- `getDailyDriverPaymentSummary`: özel yönetici yetkisi (`admin == true`) olan oturumlar için sürücü ve UTC takvim günü bazında defter özeti verir.
- Kayıt kimlikleri yolculuk kimliğine bağlıdır; tekrar tetiklenmede ikinci ödeme kaydı oluşturulmaz. Kısmi defter kaydı saptanırsa otomatik devam etmek yerine hata verip inceleme ister.

Önemli mevcut entegrasyon sınırı: şu anki yolculuk uygulaması `paymentMethod` ve kesinleşmiş `finalFare` alanlarını yazmıyor; mevcut Firestore kuralları da bu alanları sürücü/yolcu istemcisine açmıyor. Bu nedenle bu tetikleyici mevcut uygulama akışında kendiliğinden ödeme kaydı üretmez. Alanlar, ayrıca tasarlanıp güvenliği test edilmiş güvenilir bir sunucu/yönetici akışıyla sağlanmadan açılmamalıdır.

Günlük özet sorgusu için Firestore'un `paymentLedger` koleksiyonunda `driverId` eşitliği ve `createdAt` aralığını kapsayan bileşik indeks gerekebilir. İndeks dağıtımı da ayrıca test edilmelidir.

Kartta durum `awaiting_provider`, nakitte `collected_by_driver` olarak kaydedilir. Bunlar yalnızca kayıt durumlarıdır; kartın gerçekten tahsil edildiğini, sürücüye para gönderildiğini veya nakit komisyonun ödendiğini kanıtlamaz. Para hareketi kapalıdır.
