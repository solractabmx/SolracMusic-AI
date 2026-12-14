# SolracMusic AI

Plataforma híbrida de creación musical con Android (Kotlin), web y servicios de IA.

## Estado
Esta rama contiene la base de integración del proyecto. Los motores pesados requieren instalar modelos y dependencias de sistema; no se consideran operativos hasta completar sus pruebas con hardware real.

## Arquitectura
- `android-app/`: cliente Android.
- `web/`: interfaz web.
- `server/`: API central Kotlin/Ktor.
- `ai-worker/`: worker Python para inferencia musical y procesamiento de audio.
- `docs/`: arquitectura y decisiones técnicas.

## Requisitos
- JDK 17.
- Python 3.11 o superior.
- FFmpeg para procesamiento de audio.
- GPU NVIDIA recomendada para MusicGen y conversión vocal.
- Docker opcional.

## Ejecutar el worker
```bash
cd ai-worker
python -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
uvicorn app.main:app --host 0.0.0.0 --port 8090
```

El motor MusicGen es opcional y se instala por separado:
```bash
pip install -r requirements-musicgen.txt
```

Configura `.env` a partir de `.env.example`. Nunca publiques claves ni grabaciones privadas.

## Endpoints del worker
- `GET /health`
- `POST /v1/music/generate` (requiere extras de MusicGen y modelo descargado)
- `POST /v1/audio/normalize`
- `POST /v1/audio/separate` (requiere Demucs)
- `POST /v1/voice/convert` (requiere un backend RVC configurado y consentimiento explícito)

Los endpoints que dependen de modelos no instalados devuelven un error explícito; no simulan resultados.

## Seguridad
Los perfiles vocales solo deben crearse con autorización de la persona titular de la voz. Mantén las grabaciones y los modelos fuera del repositorio. Usa almacenamiento privado y elimina los temporales después del procesamiento.

## Licencia
Pendiente de definir.
