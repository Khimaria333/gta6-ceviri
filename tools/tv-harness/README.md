# TV sayfası deneme düzeneği

Telefonu taklit eden küçük sunucu, TV sayfasına stil ve ekran yazısı gönderir; `shot.py` başsız Chrome ile ekran görüntüsü alır.

```
python3 server.py items.json '{"smart": true}' &
python3 shot.py cikti.png
```
