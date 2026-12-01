# Musyn

Libreta de ideas musicales para Android: melodía en clave de sol o de fa, acordes en cifrado americano que **suenan** junto a la melodía, y letra bajo las notas. Funciona sin conexión, sin cuenta y sin nube.

## Funciones

- **Ideas:** crear, abrir, renombrar, duplicar, borrar e importar (JSON). Se guardan solas. Hay una idea de ejemplo.
- **Pentagrama** (fuente Bravura):
  - Clave de sol o de fa, armadura, compás, alteraciones, puntillos y silencios.
  - Barras de corchea agrupadas según el compás.
  - Grupos irregulares con corchete y ligaduras.
- **Ritmo:**
  - De redonda a fusa, con puntillo y doble puntillo.
  - Grupos irregulares: tresillo, dosillo, cuatrillo, quintillo, seisillo, septillo y cualquier N:M.
  - Compases simples, compuestos y de amalgama, con agrupación editable (p. ej. 2+2+3).
- **Entrada:** toque en el pentagrama (mantener pulsado para ver la nota antes de soltar) o botones Do–Si, con nombres Do-Re-Mi o C-D-E.
- **Edición:** ♯/♭/♮, subir o bajar grado u octava, mover nota, duración, ligadura, borrar, deshacer/rehacer y «ajustar notas a los compases» (parte y liga lo que cruza la barra).
- **Acordes** en cifrado americano: tríadas, sus, 6, 6/9, séptimas, 9/11/13, alteraciones, add, no3/no5, alt, inversiones y N.C. Cada acorde suena completo o reducido.
- **Letra:** sílaba a sílaba, o pegando el texto completo para repartirlo.
- **Reproducción:**
  - Melodía, acordes y bajo, cada uno con instrumento y volumen.
  - Acompañamiento mantenido, por pulso, arpegio, vals o polka.
  - Tempo, resaltado de la nota que suena y reproducción desde la nota seleccionada.
- **Transposición** a cualquier tonalidad (arriba, abajo o la más cercana, ±octava): notas, armadura y acordes.
- **Exportar** (compartir o guardar): PNG, MusicXML, ABC, texto, MIDI y JSON.

## Compilar

**Con GitHub Actions:** cada push a `main` compila el APK. Se descarga desde la pestaña *Releases* (`Musyn-N.apk`) o en *Actions → artefactos*.

**En local:** abrir con Android Studio, o ejecutar `./gradlew assembleDebug` (necesita JDK 17 y el SDK de Android). El APK sale en `app/build/outputs/apk/debug/`.

## Firma

`app/idea-musical.keystore` es una clave fija del proyecto. Sirve para que cada APK nuevo se instale encima del anterior sin perder las ideas. Está en el repositorio por comodidad. Si algún día publicas la app, crea una clave privada y guárdala como secreto de GitHub.

## Licencias

La fuente Bravura es © Steinberg Media Technologies GmbH y se distribuye bajo la SIL Open Font License 1.1 (ver `BRAVURA-OFL.txt`).
