# Mersigo finans modeli — ilk teknik temel

## Onaylanan örnek politika

- Yolcu promosyonu: %10 (1000 basis points)
- Sürücü komisyonu: normal, promosyon öncesi ücretin %20'si (2000 basis points)
- Promosyon maliyeti: Mersigo
- Sürücü hakedişi: normal ücret eksi sürücü komisyonu
- Minimum Mersigo net katkısı: yönetici tarafından belirlenecek; sabit bir TL değeri henüz onaylanmadı.
- Nakit ve kart tahsilatı ayrı izlenecek.

## 500 TL örneği

- Normal ücret: 500,00 TL
- Yolcu promosyonu: 50,00 TL
- Yolcunun ödeyeceği: 450,00 TL
- Sürücü komisyonu: 100,00 TL
- Sürücü hakedişi: 400,00 TL
- Mersigo'nun promosyon sonrası brüt payı: 50,00 TL
- Örnek diğer gider: 10,00 TL
- Mersigo net katkısı: 40,00 TL

Bu tutarlar örnektir; gerçek ödeme kuruluşu masrafları ve diğer giderler doğrulanmadan canlı tahsilat/payout tutarı olarak kullanılmamalıdır.

## Nakit ve kart uzlaşması

- Nakit: Yolcu 450 TL'yi sürücüye verir. Sürücü 400 TL hakedişini korur; 50 TL platform alacağı sürücünün cari hesabına borç yazılır.
- Kart: Platform 450 TL tahsil eder; 400 TL sürücü hakedişi ayrılır. 50 TL platformda kalır.
- Her iki yöntemde de sürücünün nihai hakedişi 400 TL, platformun giderlerden önceki brüt payı 50 TL'dir.
- Promosyon tutarı sürücüye ayrıca ikinci kez ödenmez; nakit uzlaşmasında komisyon alacağından mahsup edilir.

## Güvenlik ve uygulama sırası

1. Bu dal yalnızca hesaplama çekirdeği ve testleri içerir; mevcut APK/uygulama dosyalarına dokunmaz.
2. Tüm tutarlar kuruş cinsinden tam sayı tutulur; ekranda TL'ye çevrilir.
3. Hesaplama sunucu tarafında yapılmalıdır. İstemciden gelen ücret, indirim veya komisyon tutarları tek başına güvenilir kabul edilmemelidir.
4. Her yolculuk için tekil (idempotent) muhasebe kaydı oluşturulmalı; tekrar tetiklenme ikinci kayıt/ikinci tahsilat doğurmamalıdır.
5. İade, iptal, kısmi iade, sürücü iptali, yolcu iptali ve nakit borç kapatma işlemleri ayrı ters kayıtlarla izlenmelidir.
6. Gerçek kart tahsilatı ve sürücüye para aktarımı, seçilecek ödeme sağlayıcısının onaylı entegrasyonu olmadan yapılmaz.
7. Canlı Cloud Functions dağıtımı için Firebase projesinin Blaze planına geçmesi gerekir. Bu dalda dağıtım yapılmamıştır.

## Henüz tamamlanmamış canlı bileşenler

- Yönetici finans ayar ekranı ve minimum kâr TL tutarı
- Yolculuk tamamlanırken güvenilir son ücretin sunucuya aktarılması/doğrulanması
- Firestore finans defteri ve güvenlik kuralları
- Ödeme kuruluşu entegrasyonu ve doğrulanmış webhook akışı
- Sürücü cari hesap/haftalık uzlaşma ekranı
- İade/iptal ve mutabakat testleri
