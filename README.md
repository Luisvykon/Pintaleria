# Pintaleria

App de dibujo nativa para tablet Android (Java, sin librerías externas), pensada para la Galaxy Tab S11 y el S Pen.

- `app/src/main/java/net/pintaleria/app/core`: motor puro (trazo, relleno, simetría, ajustes), con pruebas en `test/CoreTest.java`.
- `app/src/main/java/net/pintaleria/app`: pantalla, pinceles, capas, guardado.
- `app/src/main/assets/laminas`: láminas para colorear, dibujos propios.
- `.github/workflows/apk.yml`: compila el APK en cada cambio (Actions, artefacto `Pintaleria`).

La llave de firma nunca se sube mientras el repositorio sea público.
