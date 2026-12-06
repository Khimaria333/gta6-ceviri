# TV görsel test seti

Kullanıcının TV fotoğraflarındaki ekranlar (`scenes/`, `make_scenes.py` üretir) TV sayfasında, telefonu taklit eden
küçük bir sunucuyla (`server.py`) başsız Chrome'da çizilir. `run_all.py` her sahnenin ekran görüntüsünü alır ve denetler:
yazı okunmayacak kadar küçülmüş mü, öğeler çakışıyor mu, tuş simgesinin üstüne biniyor mu, satır kutudan taşıyor mu.
GitHub iş akışında sürümden önce çalışır; sorun varsa sürüm çıkmaz. Görüntüler `tv-goruntuleri` olarak saklanır.

```
python3 -m pip install playwright
python3 make_scenes.py
python3 run_all.py cikti/              # akıllı yerleşim açık (denetlenir)
python3 run_all.py cikti/ --smart=false # eski görünüm (yalnız bilgi)
```
