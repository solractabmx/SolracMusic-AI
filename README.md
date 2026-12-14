# SolracMusic AI

Plataforma híbrida de creación musical con Android Kotlin, web y servicios de IA.

## Estado
La API Ktor acepta trabajos musicales y consulta su estado. Los metadatos de trabajos ahora se guardan en SQLite o PostgreSQL. El worker aún requiere modelos, hardware y pruebas de inferencia para generar audio real.

## Arquitectura
- android-app: cliente Android Kotlin, pendiente de integración.
- web: interfaz web, pendiente de integración.
- server: API central Kotlin/Ktor, persistencia JDBC y entrega de audio.
- ai-worker: worker Python para inferencia y procesamiento de audio.
- docs: arquitectura y decisiones técnicas.

## Requisitos
JDK 17, Python 3.11+, FFmpeg para audio y Docker opcional. GPU NVIDIA recomendada para MusicGen y conversión vocal.

## API local con SQLite
Desde la carpeta server:
1. Copia .env.example a .env y ajusta las variables.
2. Ejecuta gradle test.
3. Ejecuta gradle run.
SQLite se crea automáticamente en data/solracmusic.db.

## API con PostgreSQL y Docker
Desde server, copia .env.docker.example a .env, configura contraseñas largas y ejecuta:
docker compose --env-file .env up --build -d
PostgreSQL y los audios se conservan en volúmenes Docker.

## Worker
Desde ai-worker crea un entorno virtual, instala requirements.txt y ejecuta:
uvicorn app.main:app --host 0.0.0.0 --port 8090
MusicGen requiere además requirements-musicgen.txt, modelos descargados y hardware compatible. La clave WORKER_API_KEY debe coincidir con AI_WORKER_API_KEY del servidor.

## Proyectos musicales

La API incluye proyectos persistentes, revisiones de letras, snapshots de letras por versión y pistas organizadas por versión. Las revisiones anteriores no se sobrescriben.

### Endpoints de proyectos
- GET /api/v1/projects
- POST /api/v1/projects
- GET /api/v1/projects/{projectId}
- PUT /api/v1/projects/{projectId}
- DELETE /api/v1/projects/{projectId}
- GET /api/v1/projects/{projectId}/lyrics
- POST /api/v1/projects/{projectId}/lyrics
- GET /api/v1/projects/{projectId}/versions
- POST /api/v1/projects/{projectId}/versions
- GET /api/v1/projects/{projectId}/versions/{versionId}/tracks
- POST /api/v1/projects/{projectId}/versions/{versionId}/tracks

Las pistas registran su tipo y posición. Los archivos de audio ahora se almacenan como activos binarios asociados a un proyecto y, opcionalmente, a una versión o pista. La API limita cada carga a 100 MB, admite WAV, MP3, FLAC, OGG, M4A y AAC, genera nombres internos aleatorios y nunca utiliza el nombre enviado por el cliente como ruta de almacenamiento.

### Archivos de audio
- POST /api/v1/projects/{projectId}/assets (multipart: file obligatorio; versionId y trackId opcionales)
- GET /api/v1/projects/{projectId}/assets
- GET /api/v1/projects/{projectId}/assets/{assetId}/audio
- DELETE /api/v1/projects/{projectId}/assets/{assetId}

Los archivos se guardan en ARTIFACT_DIR/projects/{projectId}; la metadata persiste en la base de datos. La URL de reproducción se devuelve en audioUrl. La descarga/streaming requiere que el proyecto y el activo coincidan.

## Endpoints Ktor
GET /health
POST /api/v1/jobs/music
GET /api/v1/jobs
GET /api/v1/jobs/{id}
GET /api/v1/jobs/{id}/audio

Los trabajos y estados sobreviven reinicios. Ahora cada generación puede asociarse opcionalmente a `projectId` y `versionId`; el historial se consulta por proyecto y los audios generados se guardan también como activos del proyecto. Si el proceso se reinicia durante una inferencia, el trabajo se marca como failed; la inferencia no se reanuda automáticamente.

## Seguridad
Mantén el worker en una red privada. No publiques claves, audios privados ni modelos de voz. Los perfiles vocales solo deben crearse con autorización explícita de la persona titular. Los archivos .env y los volúmenes de datos no deben subirse al repositorio.

Licencia pendiente de definir.
