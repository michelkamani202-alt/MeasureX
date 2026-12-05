#!/usr/bin/env python3
"""Fabrique app/src/main/assets/web/posture.task à partir du paquet npm officiel @mediapipe/pose (Apache 2.0).

Les modèles ne sont pas réentraînés : on leur ajoute seulement la métadonnée TFLite
« NormalizationOptions » exigée par MediaPipe Tasks, puis on les réunit dans un fichier .task.

Usage : python3 pose_task.py <dossier du paquet npm> <dossier metadata de mediapipe> <sortie.task>
(le dossier metadata vient du paquet pypi mediapipe : mediapipe/tasks/metadata ; « flatbuffers » requis)
"""
import importlib.util, os, sys, zipfile
import flatbuffers

def load(directory, name):
    spec = importlib.util.spec_from_file_location(name, os.path.join(directory, name + ".py"))
    module = importlib.util.module_from_spec(spec)
    sys.modules[name] = module
    spec.loader.exec_module(module)
    return module

def add_normalization(model_bytes, mean, std, meta, schema):
    model = schema.ModelT.InitFromObj(schema.Model.GetRootAsModel(model_bytes, 0))
    assert len(model.subgraphs) == 1 and len(model.subgraphs[0].inputs) == 1
    norm = meta.NormalizationOptionsT(); norm.mean = [mean]; norm.std = [std]
    unit = meta.ProcessUnitT()
    unit.optionsType = meta.ProcessUnitOptions.NormalizationOptions; unit.options = norm
    tensor = meta.TensorMetadataT(); tensor.name = "image"; tensor.processUnits = [unit]
    tensor.content = meta.ContentT()
    tensor.content.contentPropertiesType = meta.ContentProperties.ImageProperties
    tensor.content.contentProperties = meta.ImagePropertiesT()
    tensor.content.contentProperties.colorSpace = meta.ColorSpaceType.RGB
    graph = meta.SubGraphMetadataT(); graph.inputTensorMetadata = [tensor]
    root = meta.ModelMetadataT(); root.name = "MEASUREX posture"; root.subgraphMetadata = [graph]
    root.minParserVersion = "1.0.0"
    b = flatbuffers.Builder(0); b.Finish(root.Pack(b), b"M001")
    buf = schema.BufferT(); buf.data = list(b.Output()); model.buffers.append(buf)
    entry = schema.MetadataT(); entry.name = "TFLITE_METADATA"; entry.buffer = len(model.buffers) - 1
    model.metadata = [m for m in (model.metadata or []) if m.name not in (b"TFLITE_METADATA",)] + [entry]
    out = flatbuffers.Builder(0); out.Finish(model.Pack(out), b"TFL3")
    return bytes(out.Output())

def main(package, metadata_dir, target):
    meta = load(metadata_dir, "metadata_schema_py_generated")
    schema = load(metadata_dir, "schema_py_generated")
    data = open(os.path.join(package, "pose_solution_packed_assets.data"), "rb").read()
    assert data[4:8] == b"TFL3", "détecteur de personne introuvable"
    detector = add_normalization(data, 127.5, 127.5, meta, schema)   # entrée attendue dans [-1, 1]
    landmarks = open(os.path.join(package, "pose_landmark_full.tflite"), "rb").read()
    landmarks = add_normalization(landmarks, 0.0, 255.0, meta, schema)  # entrée attendue dans [0, 1]
    with zipfile.ZipFile(target, "w", zipfile.ZIP_STORED) as z:
        for name, content in (("pose_detector.tflite", detector), ("pose_landmarks_detector.tflite", landmarks)):
            z.writestr(zipfile.ZipInfo(name, (2026, 1, 1, 0, 0, 0)), content)
    print(target, os.path.getsize(target), "octets")

if __name__ == "__main__":
    main(*sys.argv[1:4])
