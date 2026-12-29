# Prova locale di ricostruzione

**30 richieste HTTP 200 su 30**. Due container Docker arm64 identici sullo stesso Mac hanno eseguito YOLO-World v2 Small con limite di 4 CPU ciascuno e `OMP_NUM_THREADS=3`. Ogni panorama ha prodotto un burst di otto JPEG. Per ciascun burst sono state eseguite cinque ripetizioni, nell'ordine Edge HD, Cloud simulato HD, Cloud simulato con resize sul Mac.

![Tempo totale per richiesta, mediana e prima inferenza su loopback](latency.svg)

[Tabella delle mediane e della dispersione](summary.md) · [Lebombo CSV](lebombo.csv) · [Artist Workshop CSV](artist_workshop.csv) · [Diagnostica separata YOLO e depth](depth-local.json)

## Come leggere la prova

Entrambi i servizi rispondevano su loopback. `edge` identifica il container in modalità Edge, `cloud_raw` e `cloud_resized` lo stesso secondo container in modalità Cloud. Le richieste di benchmark escludono la pubblicazione. Cloud Run, WAN e ACK di salvataggio restano da misurare. Il campo `wan_body_bytes` di replay.py contabilizza i corpi HTTP per il percorso simulato, senza osservare una rete esterna.

Il resize ha ridotto il corpo della richiesta da 609.258 a 292.920 byte per Lebombo e da 1.382.082 a 749.104 byte per Artist Workshop. Sullo stesso container la mediana del tempo totale è passata da 1.622,7 a 1.620,1 ms per Lebombo e da 1.903,0 a 1.972,5 ms per Artist Workshop. Con cinque ripetizioni per gruppo, questi tempi descrivono soltanto la prova locale.

La tabella riporta mediane per gruppo sui successi HTTP 200. IQR è la differenza tra terzo e primo quartile del tempo totale, con interpolazione lineare inclusiva. I byte sono quelli del corpo della richiesta multipart e della risposta. Il tempo totale include il resize sul Mac quando previsto. Il grafico mostra ciascuna prova e la mediana. La prima inferenza segnalata dal processo compare una volta, in Lebombo Cloud simulato HD. Resta inclusa nelle statistiche insieme alle altre richieste. Questo indicatore riguarda l'inferenza dopo l'avvio del servizio.

Per rigenerare tabella e SVG dai CSV con Python 3.11, dalla radice del repository eseguire

```sh
python3 benchmarks/aggregate_local.py
```

## Ripetere il replay

I panorami pubblici CC0 provengono da Poly Haven. Le viste derivano dagli HDR equirettangolari 4K. Il repository conserva solo telemetria, senza immagini. [Lebombo](https://polyhaven.com/a/lebombo) · [Artist Workshop](https://polyhaven.com/a/artist_workshop)

Preparare l'immagine `roomlego-vision:yolo` secondo le [istruzioni Vision](../../../edge-cloud/vision/README.md). Avviare i due servizi in terminali separati.

```sh
docker run --rm --cpus=4 -e OMP_NUM_THREADS=3 -p 127.0.0.1:8000:8000 \
  -e ROOMLEGO_DEMO=1 -e ROOMLEGO_BENCHMARK=1 -e DEPLOY_MODE=edge roomlego-vision:yolo

docker run --rm --cpus=4 -e OMP_NUM_THREADS=3 -p 127.0.0.1:8001:8000 \
  -e ROOMLEGO_DEMO=1 -e ROOMLEGO_BENCHMARK=1 -e DEPLOY_MODE=cloud roomlego-vision:yolo
```

Dalla radice del repository, con FFmpeg e curl, generare le viste in una directory temporanea. Il manifest usa le dimensioni dichiarate della demo, 4 × 3 m e 5 × 3 m, e angoli nominali. Questi valori servono a costruire la richiesta assistita. Per ogni nuova prova si generano nuovi identificativi e si misurano nuovamente i tempi.

```sh
work=$(mktemp -d)
for id in lebombo artist_workshop; do
  dir="$work/${id}_hd"
  mkdir "$dir"
  curl -fsSL "https://dl.polyhaven.org/file/ph-assets/HDRIs/hdr/4k/${id}_4k.hdr" -o "$work/$id.hdr"
  for i in 0 1 2 3 4 5 6 7; do
    yaw=$((i * 45))
    if [ "$yaw" -gt 180 ]; then yaw=$((yaw - 360)); fi
    ffmpeg -i "$work/$id.hdr" \
      -vf "tonemap=mobius:param=0.25:desat=0:peak=16,format=gbrp16le,v360=input=equirect:output=flat:w=1440:h=1080:h_fov=62:v_fov=48.52:yaw=$yaw,format=yuvj444p,eq=gamma=2.2" \
      -q:v 3 -frames:v 1 -update 1 "$dir/f$i.jpg"
  done
  python3 - "$dir" "$id" <<'PY'
import json, sys, uuid
from pathlib import Path
directory, asset = Path(sys.argv[1]), sys.argv[2]
name, width = {"lebombo": ("Demo Lebombo", 4), "artist_workshop": ("Demo Workshop", 5)}[asset]
frames = [dict(index=i, filename=f"f{i}.jpg", target_deg=i*45, azimuth_deg=i*45,
               pitch_deg=0, roll_deg=0) for i in range(8)]
manifest = dict(request_id=str(uuid.uuid4()), room_name=name, building_id="bldg_casa_demo",
                mode="assisted", declared_dimensions_m=dict(width=width, depth=3),
                capture_fov_deg=62, frames=frames)
(directory / "metadata.json").write_text(json.dumps(manifest))
PY
  edge-cloud/vision/.venv/bin/python benchmarks/replay.py "$dir" \
    --edge http://127.0.0.1:8000 --cloud http://127.0.0.1:8001 \
    --network loopback --demo --authorize-upload --runs 5 --output "$work/$id.csv"
done
```

## Diagnostica depth separata

Il JSON diagnostico conserva 16 frame a 960 × 720, elaborati offline. Per ogni vista, `objects` conta le rilevazioni YOLO per classe prima della fusione. `median_center_m` è la mediana dei pixel validi nel rettangolo dal 40% al 60% di entrambi gli assi, dopo aver mascherato persone e arredi. I tempi YOLO e Depth Anything sono misurati per singola vista in questa prova separata.

Le mediane centrali vanno da 2,240 a 3,604 m per Lebombo e da 1,908 a 3,805 m per Artist Workshop. Rappresentano stime del modello sui pixel visibili. Senza misure di riferimento e verifiche delle pose restano aperte accuratezza e fattibilità della geometria automatica. Per una conclusione metrica servono almeno due stanze misurate con angoli verificati. [Procedura per Huawei e comando offline](../../README.md#spike-offline-su-un-burst-huawei)
