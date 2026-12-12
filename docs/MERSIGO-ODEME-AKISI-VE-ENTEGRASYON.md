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
- Sürücüden alınacak hizmet bedeli: 45 TL komisyon + örnek %20 KDV olan 9 TL = 54 TL.
- MERSİGO'nun sürücüye promosyon desteği: 50 TL.
- Ön mahsuplaşma: 54 - 50 = 4 TL sürücünün MERSİGO'ya borcu olarak görünür. Bu yalnızca örnek hesaplamadır; nihai tahsil/mahsup yöntemi mali müşavir ve ödeme kuruluşuyla yazılı teyit edilmelidir.

Promosyonsuz 300 TL nakit yolculukta sürücü 300 TL tahsil eder; örnek varsayımla 45 TL komisyon + 9 TL KDV olmak üzere 54 TL hizmet bedeli ayrı izlenir. KDV/fatura ve tahsil yöntemi ayrıca mali müşavirle netleştirilir. Bu örnek hesaplama muhasebe veya hukuki görüş değildir.

## 4. Hesaplama kodu

`functions/payment-calculator.js` yalnızca önizleme üretir:

- Kartta: yolcudan kartla tahsil edilecek tutar, MERSİGO promosyon finansmanı ve sürücüye öngörülen hak ediş aktarımı ayrı alanlardır.
- Nakit: sürücünün yolcudan tahsil ettiği nakit, MERSİGO'nun promosyon desteği ve sürücünün komisyon ve komisyon KDV'sinden oluşan hizmet bedeli ayrı gösterilir. `cashNetDueFromDriver` pozitifse sürücü MERSİGO'ya borçludur; negatifse MERSİGO sürücüye borçludur.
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
- `getDailyDriverPaymentSummary`: özel yönetici yetkisi (`admin == true`) olan oturumlar için sürücü ve Europe/Istanbul takvim günü bazında defter özeti verir.
- Kayıt kimlikleri yolculuk kimliğine bağlıdır; tekrar tetiklenmede ikinci ödeme kaydı oluşturulmaz. Kısmi defter kaydı saptanırsa otomatik devam etmek yerine hata verip inceleme ister.

Önemli mevcut entegrasyon sınırı: şu anki yolculuk uygulaması `paymentMethod` ve kesinleşmiş `finalFare` alanlarını yazmıyor; mevcut Firestore kuralları da bu alanları sürücü/yolcu istemcisine açmıyor. Bu nedenle bu tetikleyici mevcut uygulama akışında kendiliğinden ödeme kaydı üretmez. Alanlar, ayrıca tasarlanıp güvenliği test edilmiş güvenilir bir sunucu/yönetici akışıyla sağlanmadan açılmamalıdır.

Günlük özet sorgusu için Firestore'un `paymentLedger` koleksiyonunda `driverId` eşitliği ve `createdAt` aralığını kapsayan bileşik indeks gerekebilir. İndeks dağıtımı da ayrıca test edilmelidir.

Kartta durum `awaiting_provider`, nakitte `collected_by_driver` olarak kaydedilir. Bunlar yalnızca kayıt durumlarıdır; kartın gerçekten tahsil edildiğini, sürücüye para gönderildiğini veya nakit komisyonun ödendiğini kanıtlamaz. Para hareketi kapalıdır.


## 11. Yolculuk öncesi ödeme yöntemi seçimi ve yöntem değiştirme

Kullanıcının onayladığı davranış:

1. Yolcu, taksi çağrısını göndermeden önce ödeme yöntemini seçer: `card` veya `cash`.
2. Kartın ön kontrolü/ödeme kuruluşu işlemi başarısızsa yolculuk çağrısı otomatik olarak gönderilmiş sayılmaz. Yolcuya nakde geçme seçeneği gösterilir.
3. Yolcu `cash` seçerse seçimi kaydedilir ve taksi çağrısı normal şekilde gönderilir. Bu aşamada sürücüden kart tahsilatı yapılmış gibi bir sonuç üretilmez.
4. Yolculuk sırasında veya bitişinde ödeme yöntemi değişikliği istenirse yeni yöntem doğrudan uygulanmaz. Yolcunun ve atanmış sürücünün ayrı ayrı onayı beklenir.
5. İki onay da aynı değişiklik isteğine ait olmalı; eski veya yinelenmiş onay yeni isteği onaylamamalıdır. Taraflardan biri reddederse mevcut yöntem korunur.
6. Yolculuk sonunda sürücünün önerdiği son ücret, yolcuya gösterilir ve yolcunun onayı alınır. Kesin ücret ve ödeme kaydı istemcinin doğrudan yazdığı alanlardan değil, sunucunun doğruladığı bir işlemden oluşturulur.
7. Kart tahsilatı sağlayıcı entegrasyonu kurulana kadar yalnızca test/hesaplama durumundadır. Kartın başarısız olması `paid` durumuna çevrilmez. Nakit seçeneğine geçilirse nakit tahsilat, sürücünün ayrıca doğrulamasına kadar `cash_due` olarak izlenir; sürücü onayı olmadan `cash_collected` sayılmaz.
8. Karttan nakde geçiş veya tekrar kart denemesi aynı yolculuk için ikinci bir tahsilat kaydı oluşturmamalıdır. Her yöntem değişikliği benzersiz bir değişiklik kimliğiyle izlenir.

### Önerilen sunucu durumları

- İlk seçim: `selected_card` veya `selected_cash`.
- Kart ön kontrolü: `card_check_pending`, `card_check_failed`, `card_ready`.
- Nakit fallback: `cash_selected_before_request`.
- Yolculuk içi yöntem değişikliği: `method_change_pending`, `method_change_confirmed`, `method_change_rejected`.
- Son ödeme: `awaiting_final_fare_confirmation`, `awaiting_payment`, `card_payment_failed`, `cash_due`, `cash_collected`, `paid`, `unpaid_review`.

Bu durum adları tasarım sözleşmesidir; mevcut Android uygulamasına ve Firestore şemasına henüz bağlanmış değildir. İstemcilerin ödeme yöntemi, kesin ücret, tahsilat veya ödeme sonucunu serbestçe değiştirmesine izin verilmez. Sunucu tarafı doğrulama ve güvenlik kuralları test edilmeden bu alanlar Firestore istemci yazımına açılmaz.


### Sunucu tarafı yöntem değişikliği altyapısı

Geliştirme dalına iki callable işlev eklendi:

- `requestRidePaymentMethodChange`: yalnızca yolcu veya atanmış sürücüden gelen isteği kabul eder; yolculuk aktif olmalı ve mevcut yöntem ile yeni yöntem farklı olmalıdır. Aynı yolculukta bekleyen ikinci bir istek açılamaz.
- `respondRidePaymentMethodChange`: yalnızca diğer yolculuk tarafının yanıtını kabul eder. Ret halinde mevcut yöntem korunur; iki taraf da onaylarsa sunucu `rideRequests.paymentMethod` alanını günceller.

İstekler `ridePaymentMethodChanges/{rideId}` altında tutulur. Firestore kuralları bu kayıtların yalnızca yolcuya, atanmış sürücüye ve yöneticiye okunmasına izin verir; istemci doğrudan oluşturamaz veya değiştiremez. Bu işlevler yalnızca seçili ödeme yöntemini günceller; kart tahsilatı, nakit tahsilat teyidi veya para transferi yapmaz.

Yolcu uygulamasında çağrı öncesi ödeme seçimi eklendi: `Nakit` veya `Kart (test)`. Seçim yeni `rideRequests` belgesine `paymentMethod` olarak yazılır. Firestore oluşturma kuralı yalnızca `cash` ve `card` değerlerini kabul eder. Kart seçeneği ekranda açıkça test olarak işaretlidir; canlı kart tahsilatı değildir.

Bu geliştirme dalındaki Android ve Firebase kodları henüz derlenip/emülatörde test edilmemiş ve Firebase'e dağıtılmamıştır. Sürücü uygulamasına yöntem değişikliği bildirimi/yanıt ekranı ve yolcu uygulamasına istek/yanıt ekranı eklenmesi, ardından otomatik testler ve güvenlik kuralı testleri gereklidir.


## 12. Kesin ücret onayı ve uygulama bağlantısı (geliştirme dalı)

Yeni sunucu akışı:
- proposeRideFinalFare: yalnızca atanmış sürücü aktif yolculuk için pozitif ve sınırlandırılmış TL tutarı önerebilir. Bekleyen bir öneri varken ikinci öneri açılamaz.
- respondRideFinalFare: yalnızca yolcu onaylayabilir veya reddedebilir. Onayda sunucu finalFare alanını yazar ve yolculuğu completed yapar; ret halinde yolculuk aktif kalır.
- rideFinalFareProposals/{rideId} kayıtları yalnızca yolcu/sürücü/yönetici tarafından okunabilir; istemci doğrudan yazamaz.
- Firestore sürücü güncelleme kuralından completed ve completedAt yazma yetkisi çıkarıldı. Böylece sürücü istemcisi yolculuğu ücret onayı olmadan tamamlayamaz.
- Sürücü ekranında kesin ücret düzenlenip yolcu onayına gönderilebilir. Yolcu uygulaması öneri belgesini dinleyerek onay/ret ekranı gösterir.
- Sürücü ve yolcu uygulamalarında karşı tarafın ödeme yöntemi değişikliği isteğine onay/ret penceresi eklendi. Yöntem değiştirme isteğini başlatma kontrolleri henüz her iki uygulamanın ekranlarına tamamlanmış değildir.

Önemli: Kod değişiklikleri yalnızca feature/mersigo-payment-foundation dalındadır. Android derlemesi, Node testleri, Firestore Rules Emulator testi ve uçtan uca test henüz çalıştırılmadı. Firebase deploy, ana dala birleştirme, APK üretimi/yayımlama ve canlı ödeme işlemi yapılmadı.
