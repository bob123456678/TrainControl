# TrainControl para Märklin Central Station 2 y 3

[English](../../Readme.md)

Con TrainControl puede manejar su maqueta de trenes desde el ordenador. Es un programa gratuito y de código abierto para Windows, macOS y Linux que funciona junto con su Central Station. Tanto si tiene trenes Märklin o Trix como DCC, puede conducirlos usted o dejar que circulen solos.

<img src="../../assets/languages/main_es.png?raw=true" alt="La ventana principal de TrainControl en español: a la izquierda, las locomotoras asignadas a las letras del teclado; a la derecha, la velocidad, la imagen y las funciones de la locomotora elegida" width="792">

## Qué puede hacer

* **Conducir con el teclado.** Cada locomotora tiene su letra: púlsela y ya la está manejando. En una página caben 26 locomotoras, y puede tener hasta 50 páginas.
* **Aprovechar los datos de su Central Station.** Las locomotoras, sus imágenes y el diagrama de vías se importan automáticamente.
* **Manejar todo desde el diagrama de vías.** Haga clic en un desvío, una señal o un itinerario para accionarlo. Los sensores s88 muestran qué vías están ocupadas.
* **Crear itinerarios.** Accionan desvíos y señales, controlan locomotoras y pueden activarse con un sensor.
* **Dejar que los trenes circulen solos.** Usted indica en el diagrama dónde están las estaciones y qué trenes hay en ellas. TrainControl busca los recorridos y acciona los desvíos. En el programa se llama `Autonomía`.

## Qué necesita

* Una Märklin Central Station 2, 3 o 3 Plus. Para importar el diagrama de vías de una Central Station 3 hace falta la versión 2.5.0 de su software o una posterior.
* Un ordenador en la misma red, por cable o wifi.
* Java 8 o posterior. Recomendamos Java 21.
* Para la circulación automática, también sensores s88 y desvíos digitales.

## Descargar

1. Instale Java, por ejemplo [Temurin 21 JRE](https://adoptium.net/temurin/releases/?version=21), que es gratuito. Elija el `JRE` para su sistema: el archivo `.msi` en Windows o el archivo `.pkg` en Mac. Deje las opciones que propone el instalador.
2. Descargue [la última versión de `TrainControl.jar`](https://github.com/bob123456678/TrainControl/releases/latest) y guárdela en una carpeta aparte. TrainControl también guarda allí sus datos.

## Primeros pasos

1. **Compruebe que las vías están libres.** TrainControl da corriente a las vías al iniciarse. Puede cambiarlo más adelante en `Preferencias` > `Inicio`.
2. **Abra el programa.** Haga doble clic en `TrainControl.jar`. Si el cortafuegos de Windows pregunta, permita el acceso de Java en redes privadas. TrainControl se mantiene delante de las demás ventanas. Puede cambiarlo en `Preferencias` > `Ventana siempre visible`.
3. **Conéctese.** Pulse `Detección automática` o escriba la dirección IP de la Central Station. Le recomendamos configurar una dirección IP fija en la Central Station. De lo contrario, el router puede asignarle una nueva. En ese caso, TrainControl vuelve a pedir la dirección al iniciarse y usted pulsa `Detección automática` cada vez.
4. **Active la difusión CAN (broadcast) en la Central Station.** Sin este ajuste, TrainControl no se entera de lo que cambia en la maqueta. La [guía en inglés](../../Readme.md#download-and-run-traincontrol) lo muestra con imágenes. Después, reinicie TrainControl.
5. **Conduzca.** Pulse **W**, luego **Ctrl+A**, y elija una locomotora que esté en la vía. Las flechas arriba y abajo cambian la velocidad, y las flechas izquierda y derecha, el sentido de la marcha. La barra espaciadora detiene la locomotora al instante y **Esc** corta la corriente de las vías. **Alt+G** la vuelve a dar.
6. **Asigne las demás locomotoras.** Al principio, solo una locomotora tiene tecla, la **Q**. Para cada una de las demás, haga clic en una tecla libre de la ventana y elija la locomotora.

TrainControl aparece en el idioma de su ordenador.

## Más información

Las guías completas solo están en inglés:

* [Todas las funciones](../../Readme.md#overview)
* [La circulación automática, paso a paso](../../Automation.md)
* [Todos los atajos de teclado](../keyboard.md)
* [Si algo no funciona](../../Readme.md#troubleshooting)
