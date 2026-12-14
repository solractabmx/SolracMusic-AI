# Arquitectura de SolracMusic AI

## Flujo
Android/Web -> Ktor API -> cola de trabajos -> AI Worker -> almacenamiento privado -> cliente.

## Motores
1. Music Engine: adaptador de generación instrumental (MusicGen inicial); futuras integraciones para modelos de canción completa con letra y voz.
2. Voice Engine: adaptador RVC para conversión de voz cantada. La clonación/entrenamiento de una identidad vocal es una etapa distinta y requiere dataset consentido, entrenamiento, validación y controles de acceso.
3. Audio Engine: normalización y separación de stems mediante FFmpeg/Demucs.

## Decisiones
- Los modelos no se descargan durante el arranque de la API.
- Los procesos GPU se ejecutan en workers aislados.
- Los trabajos son asíncronos y reportan estados explícitos.
- Los archivos de voz y audio son privados por defecto.
- Ningún endpoint devuelve éxito si el modelo requerido no está disponible.

## Contratos
Los clientes llaman a Ktor. Ktor autentica, valida y enruta. El worker no debe exponerse directamente a Internet en producción; debe estar detrás de la API y de una red privada.
