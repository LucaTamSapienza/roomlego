"""Write a standalone, offline comparison of the synthetic lecture hall."""

from room_trials import classroom, hall_trial

CASES = [
    (
        "Lente a 1,45 m",
        {},
        "La lente è nel punto previsto. Il sistema conosce la direzione dei banchi solo nelle due prove sperimentali.",
    ),
    (
        "Lente a 1,30 m",
        {"height": 1.3},
        "Un errore di 15 cm cambia la scala. L’ultimo metodo riceve l’altezza effettiva della lente.",
    ),
    (
        "Fuori centro",
        {"offset": 0.4},
        "Il punto di scatto è spostato di 40 cm a destra. Solo l’ultimo metodo conosce questo scarto.",
    ),
    (
        "Braccio a 30 cm",
        {"radius": 0.3},
        "La lente si muove su un cerchio di raggio 30 cm. L’ultimo metodo conosce il raggio.",
    ),
    (
        "Mobili più alti",
        {"furniture_error": 0.08},
        "Tutti i mobili sono 8 cm più alti. Anche con la lente calibrata, le altezze di catalogo introducono un errore.",
    ),
    (
        "Riquadri imprecisi",
        {"noise": 0.02},
        "Ogni lato del riquadro varia fino al 2% del lato corrispondente della foto. È una sola simulazione con seme fisso.",
    ),
]
METHODS = [
    ("standard", "App 0.10", "Base sul pavimento e ripiego a parete"),
    ("top", "Bordo superiore", "Lente stimata a 1,45 m, al centro"),
    ("calibrated", "Bordo + misure", "Posizione e altezza reali della lente"),
]


def chart(result, items):
    svg = [
        '<svg viewBox="-12 -12 474 424" role="img" aria-label="Centri proposti sulla pianta di riferimento">'
    ]
    svg.append(
        '<rect width="450" height="400" fill="#faf9f5" stroke="#64736f" stroke-width="2"/>'
    )
    for x in range(50, 450, 50):
        svg.append(f'<path d="M{x} 0v400" stroke="#e9e9e1"/>')
    for y in range(50, 400, 50):
        svg.append(f'<path d="M0 {y}h450" stroke="#e9e9e1"/>')
    for obj in items:
        x, y, w, d = (50 * obj[k] for k in ("x_m", "y_m", "w_m", "d_m"))
        svg.append(
            f'<rect x="{x - w / 2:.2f}" y="{y - d / 2:.2f}" width="{w:.2f}" height="{d:.2f}" rx="3" fill="#e1e6e1" stroke="#9eaaa5"/>'
        )
    for obj in result["centers"]:
        x, y = 50 * obj["x_m"], 50 * obj["y_m"]
        if "desk" in obj["type"]:
            svg.append(
                f'<rect x="{x - 5:.2f}" y="{y - 5:.2f}" width="10" height="10" rx="1" fill="#006962"/>'
            )
        else:
            svg.append(f'<circle cx="{x:.2f}" cy="{y:.2f}" r="5" fill="#cd4b19"/>')
    return "".join(svg) + "</svg>"


def render():
    _, items = classroom()
    controls, panels, styles = [], [], []
    for i, (name, options, note) in enumerate(CASES):
        checked = "checked" if i == 0 else ""
        controls.append(
            f'<input type="radio" name="case" id="c{i}" {checked}><label for="c{i}">{name}</label>'
        )
        styles.append(f"#c{i}:checked~#p{i}{{display:block}}")
        cards = []
        for method, title, subtitle in METHODS:
            result = hall_trial(54, -10, method=method, include_centers=True, **options)
            cards.append(f"""<article><h2>{title}</h2><small>{subtitle}</small>
            <div class="score">{result["matched_30cm"]}<span> / 50 entro 30 cm</span></div>
            {chart(result, items)}
            <footer>{result["proposals"]} proposte · {result["matched_60cm"]} entro 60 cm</footer></article>""")
        panels.append(
            f'<section id="p{i}"><p>{note}</p><div class="cards">{"".join(cards)}</div></section>'
        )
    return (
        """<!doctype html><html lang="it"><meta charset="utf-8"><meta name="viewport" content="width=device-width,initial-scale=1">
<title>RoomLego · Prova in aula</title>
<style>
*{box-sizing:border-box}body{margin:0;background:#f2f3ee;color:#192f30;font:16px/1.45 system-ui,sans-serif}
main{max-width:1460px;margin:auto;padding:3vw}header{font-weight:700;letter-spacing:.11em;color:#006962;font-size:13px}
h1{font-size:clamp(28px,3vw,46px);letter-spacing:-.04em;margin:8px 0}
h2{font-size:22px;margin:0}p{margin:8px 0 18px}label{border-radius:8px;background:#fff;padding:9px 14px;cursor:pointer;display:inline-block;margin:0 6px 6px 0;font-weight:600;font-size:14px}
input{position:absolute;opacity:0;width:1px;height:1px}input:checked+label{background:#005e58;color:white}input:focus-visible+label{outline:3px solid #ee9b40}
section{display:none}.cards{display:grid;grid-template-columns:repeat(3,minmax(0,1fr));gap:16px}
article{background:white;border:1px solid #dfe4de;border-radius:16px;padding:1.55vw}small,footer,aside,.score span{font-size:14px;color:#425657}
.score{margin:10px 0 4px;font-size:36px;font-weight:750}.score span{font-weight:500}svg{display:block;width:100%}footer{margin-top:7px}
aside{margin-top:16px}b{color:#006962}strong{color:#bb4111}
@media(max-width:850px){.cards{grid-template-columns:1fr}article{padding:18px}}
"""
        + "".join(styles)
        + """</style><main><header>ROOMLEGO · ESPERIMENTO 0.10</header>
<h1>Come cambia la pianta di un’aula</h1>
<p>Simulazione con otto foto, 24 banchi, 24 sedie, cattedra e poltrona. Ogni prova cambia un solo parametro.</p>
"""
        + "".join(controls + panels)
        + """
<aside>Gli ingombri grigi sono il riferimento. I simboli segnano i centri stimati di <b>■ banchi e cattedra</b> e <strong>● sedie e poltrona</strong>.
Ogni quadretto della griglia misura 1 m per lato. Ogni riferimento conta al massimo una volta e solo a parità di tipo.</aside>
<aside>La simulazione usa solidi rettangolari con tipi già noti e senza mascheramento reciproco. La seconda e la terza colonna usano un prototipo offline.
Il punteggio valuta la posizione dei centri. Non verifica orientamento, riconoscimento su foto reali o qualità del 3D.</aside></main></html>"""
    )


if __name__ == "__main__":
    print(render())
