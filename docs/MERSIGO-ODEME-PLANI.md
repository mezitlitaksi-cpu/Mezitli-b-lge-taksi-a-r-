# MERSİGO ödeme hesaplama temeli

Bu klasördeki `payment-calculator.js`, onaylanan başlangıç modelinin yalnızca hesaplama önizlemesini sağlar:

- Platform komisyonu: yolculuk bedelinin %15'i.
- Komisyon KDV'si: komisyon üzerine ayrıca hesaplanır; varsayılan %20 yalnızca örnek/test değeridir ve yapılandırılabilir.
- Yolcu promosyonu: yolcu tahsilatından düşülür ve MERSİGO tarafından finanse edilmiş olarak işaretlenir.
- Sürücü hak edişi önizlemesi: yolculuk bedeli eksi %15 komisyon ve komisyon üzerinden ayrıca hesaplanan KDV; promosyon sürücü hak edişini azaltmaz.
- Komisyon KDV'si ayrı vergi kalemi olarak raporlanır ve onaylanan toplam hizmet bedeline dahil edilerek sürücü mahsuplaşmasında gösterilir; gerçek fatura/mahsup yöntemi mali müşavir teyidine tabidir.

## Önemli sınırlar

Bu kod **para tahsil etmez, ödeme göndermez, fatura düzenlemez ve canlı yolculuklara bağlanmaz**. Yalnızca hesaplama önizlemesi üretir. `moneyMovementEnabled` her zaman `false` değerindedir.

Canlıya geçmeden önce mali müşavir ve ödeme kuruluşuyla şu konular yazılı olarak netleştirilmelidir:
1. Taksi taşıma hizmetinin fatura/makbuz sorumlusu ve uygulanacak KDV oranı.
2. Platform hizmet faturasının muhatabı ve komisyonun hangi matrah üzerinden hesaplanacağı.
3. %15 komisyon + KDV'nin sürücüden ayrıca tahsil edilmesi veya hak edişten mahsup edilmesi yöntemi.
4. Kart tahsilatı, nakit yolculuk, iade, iptal, ödeme kuruluşu masrafları ve günlük aktarım akışı.
5. Promosyonun vergi/muhasebe kaydı ve kampanya limitleri.

Canlı entegrasyondan önce ayrıca sunucu tarafı yetkilendirme, idempotency, değiştirilemez muhasebe defteri, ödeme kuruluşu webhook doğrulaması, mutabakat ve güvenlik kuralları test edilmelidir.

## Testler

Node.js 20 ile:

```sh
node --test functions/payment-calculator.test.js
```
