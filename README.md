# Shelf Aware

App Android para situar cada cómic Marvel: a qué evento y serie pertenece, qué leer antes y después, y en qué tomos españoles está recopilado.

## Compilar

Hace falta JDK 17 o posterior y el SDK de Android 35.

    ./gradlew :app:assembleRelease

Pruebas: `./gradlew :app:testDebugUnitTest`. Con `-Proborazzi.test.record=true` guarda capturas en `app/build/shots`.

## Datos

`app/src/main/assets/catalog.db` se genera con `tools/build_catalog.py`:

- **Equivalencias USA-España y fechas:** fichas.universomarvel.com.
- **Órdenes de lectura:** comicbooktreasury.com, en `tools/eventos/*.txt`. Los títulos y resúmenes están en `tools/eventos.json`, y las correcciones a mano, en `tools/correcciones.json`.
- **Portadas:** la app las carga de fichas.universomarvel.com. Si no hay portada USA, usa la de una edición española o, con una clave, la de Comic Vine. No se incluyen en el proyecto.

El catálogo recopila trabajo de esas webs para uso personal. Antes de publicar la app o este repositorio, pide permiso a Universo Marvel y a Comic Book Treasury. Comic Vine no permite el uso comercial de su API.

- **Etapas de la línea temporal:** `tools/etapas.tsv`. Un evento nuevo cae en la última etapa.
- **Textos en inglés del catálogo:** `tools/en/`. Todo lo que se añada en español tiene que estar también ahí: si falta algo, el generador se detiene y dice qué.

## Catálogo semanal

La tarea `.github/workflows/catalogo.yml` se ejecuta cada lunes, y también al cambiar algo en `tools/`:

1. `tools/fetch_sources.py` pide a Universo Marvel solo las páginas que han cambiado. Lo reciente se revisa cada semana; las series antiguas, cada cuatro, y el resto de fichas y meses, cada trece.
2. `tools/build_catalog.py` rehace el catálogo.
3. `tools/fetch_credits.py` pide a Marvel Database (CC BY-SA) los autores y la fecha de los números nuevos. Los demás están en `tools/creditos.tsv`.
4. `tools/check_catalog.py` lo compara con el publicado. Si ha perdido datos, no se publica.
5. Las pruebas de la app comprueban que lo entiende.
6. Se publica en la versión `catalogo` del repositorio: `catalogo-v1.json` y los datos comprimidos.

La app (`CatalogUpdate`) lo mira una vez al día, comprueba la suma SHA-256 y lo estrena al volver a abrirse. Si cambian las tablas, sube a la vez el 1 de `catalogo-v1.json` en la tarea y `SCHEMA` en la app: así las apps antiguas nunca reciben un catálogo que no entienden.

Los eventos nuevos se añaden a mano en `tools/`. Al subirlos, llegan a las apps sin instalar otra versión.

Para rehacerlo en tu equipo: `python3 tools/fetch_sources.py fuentes && python3 tools/build_catalog.py fuentes`. La primera descarga tarda cerca de media hora.

## Buscar por autor y por fecha

La búsqueda entiende autores («Hickman»), fechas («mayo 2006», «05/2006», «2006») y fechas con serie o autor («vengadores 2012»): ver `Period.find` y `Catalog.search`. `AuthorScreen` muestra los tomos en los que alguien firma al menos la mitad de los números y sus series USA; `DateScreen`, todo lo publicado en un año o un mes. La fecha USA es la de portada.

## La línea de luz

`ui/Light.kt` dibuja la línea temporal: un haz de dos hebras (`ray`) que se concentra en un núcleo en cada parada (`core`). Cada etapa tiene su color (`LightStages` y `DarkStages` en `ui/Theme.kt`). Al entrar una parada en pantalla baja un pulso de luz, la parada se mece y a los cuatro segundos queda quieta. Si el móvil tiene quitadas las animaciones, aparece ya quieta.

Con `FOTOGRAMAS=1`, la prueba `movimiento` guarda el movimiento fotograma a fotograma en `app/build/shots/film`.

## Idiomas, tema y accesibilidad

Los textos de la interfaz están en `res/values` (inglés, para cualquier otro idioma) y `res/values-es`. El idioma y el tema siguen al móvil y se cambian en Ajustes. Para añadir un idioma: otra carpeta `values-xx`, su código en `res/xml/locales.xml` y en `Languages.TAGS`, y sus columnas en el catálogo.

Las pruebas comprueban que los idiomas tengan los mismos textos, el contraste AA (4,5:1 en texto y 3:1 en controles) en los dos temas, y que todo lo que se pulsa mida 48 dp y tenga nombre. También recorren las pantallas principales con la letra al doble.

El nombre visible es Shelf Aware, pero el identificador sigue siendo `com.continuara.app`: si cambia, Android la trata como otra app y se pierden los datos.

## Firma

`firma/debug.keystore` firma la app. Consérvala: con otra clave, Android obliga a desinstalar la versión anterior y se pierden los leídos y la colección. No está en este repositorio: se guarda aparte y hay que copiarla en esa ruta. Sin ella el proyecto compila igual, pero con otra firma.

## Escáner

El lector de códigos es el de Google Play, así que la app no pide permiso de cámara. Los códigos de barras salen de las fichas de Universo Marvel (tabla `isbn`); los que faltan se asocian a mano desde la app y se guardan en el móvil.

## Diseño

Las portadas mandan. Cada ficha toma el color de su portada, y los eventos se presentan como viñetas en diagonal. El color tiene significado: magenta, imprescindible o leído; cian, opcional; amarillo, está en tu colección.

## Sinopsis y novedades (1.4)

- **Sinopsis**: `tools/sinopsis.tsv` trae las de los números imprescindibles, redactadas para la app y sin destripes. El resto se buscan al abrir el número (`SynopsisRepo`): ficha de Universo Marvel, presentación de la editorial o argumento de Marvel Database (CC BY-SA), y se guardan en el móvil. Lo que llega en inglés se traduce en el propio móvil con ML Kit; el modelo se descarga una vez, con wifi.
- **Novedades USA**: `Updates` pregunta una vez al día a la API de Marvel Database por los meses de portada cercanos y añade los números nuevos al catálogo (`Catalog.add`). Los que continúan una serie conocida entran en ella. Los tomos españoles y los eventos llegan con el catálogo semanal.
- **Leído**: `ReadFrame` apaga la portada y dibuja un marco de 2 dp separado 2 dp.

## Contexto y colección (1.5)

- **Contexto**: `tools/contexto.tsv` dice qué conviene leer antes de cada evento (necesario o recomendable) y por qué. `Catalog.reading` lo aplica a un número, un tomo o un evento; fuera de los eventos usa aquellos por los que pasa la misma serie.
- **Tomos a mano**: `tools/tomos.tsv` añade los que la fuente principal aún no recoge.
- **Mi colección**: búsqueda y filtros por colección y progreso, siempre a la vista; orden por colección o por cronología USA.
