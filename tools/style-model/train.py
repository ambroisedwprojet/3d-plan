import os, csv, json, time, sys
os.environ["TF_CPP_MIN_LOG_LEVEL"] = "2"
import numpy as np
import tensorflow as tf
import keras
from keras import layers

ROOT = "/tmp/train/data/Pinterest Interior Design Images and Metadata"
OUT = "/tmp/train/out"
os.makedirs(OUT, exist_ok=True)
STYLES = ["boho", "industrial", "minimalist", "modern", "scandinavian"]
ROOMS = ["bathroom", "bedroom", "kitchen", "living_room"]
IMG = 224

def rows(name):
    out = []
    with open(os.path.join(ROOT, name), newline="", encoding="utf-8") as f:
        for r in csv.DictReader(f):
            rel = r["image_path"].replace("\\", "/").split("data/raw/")[-1]
            p = os.path.join(ROOT, rel)
            if os.path.exists(p):
                out.append((p, STYLES.index(r["style"]), ROOMS.index(r["room_type"])))
    return out

train, val, test = rows("train_data.csv"), rows("val_data.csv"), rows("test_data.csv")
print("images", len(train), len(val), len(test), flush=True)

def load(path):
    b = tf.io.read_file(path)
    im = tf.io.decode_jpeg(b, channels=3)
    return im

def views(im, train_mode):
    im = tf.cast(im, tf.float32)
    full = tf.image.resize(im, (IMG, IMG), antialias=True)
    out = [full]
    if train_mode:
        out.append(tf.image.flip_left_right(full))
        h = tf.shape(im)[0]; w = tf.shape(im)[1]
        s = tf.minimum(h, w)
        crop = tf.image.crop_to_bounding_box(im, (h - s) // 2, (w - s) // 2, s, s)
        crop = tf.image.resize(crop, (IMG, IMG), antialias=True)
        out.append(crop)
        out.append(tf.image.flip_left_right(crop))
    return out

base = keras.applications.MobileNetV2(input_shape=(IMG, IMG, 3), include_top=False, weights=None, alpha=1.0)
base.load_weights("/tmp/train/weights/mobilenet_v2_1.0_224_no_top.h5")
inp = keras.Input((IMG, IMG, 3))
x = layers.Rescaling(1 / 127.5, offset=-1)(inp)
x = base(x, training=False)
feat_out = layers.GlobalAveragePooling2D()(x)
extractor = keras.Model(inp, feat_out)

def features(items, train_mode):
    X, S, R = [], [], []
    t0 = time.time()
    batch, meta = [], []
    def flush():
        if not batch: return
        f = extractor.predict(np.stack(batch), verbose=0, batch_size=32)
        X.extend(f); 
        for s, r in meta: S.append(s); R.append(r)
        batch.clear(); meta.clear()
    for i, (p, s, r) in enumerate(items):
        try:
            im = load(p)
        except Exception as e:
            print("illisible", p, e); continue
        for v in views(im, train_mode):
            batch.append(v.numpy()); meta.append((s, r))
        if len(batch) >= 64: flush()
        if i % 400 == 0: print(f"  {i}/{len(items)} {time.time()-t0:.0f}s", flush=True)
    flush()
    return np.array(X, np.float32), np.array(S), np.array(R)

cache = os.path.join(OUT, "features.npz")
if os.path.exists(cache):
    d = np.load(cache)
    Xtr, Str, Rtr, Xva, Sva, Rva, Xte, Ste, Rte = [d[k] for k in ["Xtr","Str","Rtr","Xva","Sva","Rva","Xte","Ste","Rte"]]
else:
    Xtr, Str, Rtr = features(train, True)
    Xva, Sva, Rva = features(val, False)
    Xte, Ste, Rte = features(test, False)
    np.savez(cache, Xtr=Xtr, Str=Str, Rtr=Rtr, Xva=Xva, Sva=Sva, Rva=Rva, Xte=Xte, Ste=Ste, Rte=Rte)
print("caractéristiques", Xtr.shape, Xva.shape, Xte.shape, flush=True)

# têtes : style (5) et pièce (4)
fin = keras.Input((Xtr.shape[1],))
h = layers.Dropout(0.35)(fin)
h = layers.Dense(384, activation="relu", kernel_regularizer=keras.regularizers.l2(1e-4))(h)
h = layers.Dropout(0.4)(h)
so = layers.Dense(len(STYLES), activation="softmax", name="style")(h)
ro = layers.Dense(len(ROOMS), activation="softmax", name="room")(layers.Dropout(0.3)(fin))
heads = keras.Model(fin, [so, ro])
heads.compile(optimizer=keras.optimizers.Adam(1e-3), loss={"style": "sparse_categorical_crossentropy", "room": "sparse_categorical_crossentropy"},
              metrics={"style": "accuracy", "room": "accuracy"})
cb = [keras.callbacks.EarlyStopping(monitor="val_style_accuracy", mode="max", patience=12, restore_best_weights=True)]
heads.fit(Xtr, {"style": Str, "room": Rtr}, validation_data=(Xva, {"style": Sva, "room": Rva}), epochs=120, batch_size=64, verbose=0, callbacks=cb)
ps, pr = heads.predict(Xte, verbose=0)
acc_s = float((ps.argmax(1) == Ste).mean()); acc_r = float((pr.argmax(1) == Rte).mean())
top2 = float(np.mean([Ste[i] in ps[i].argsort()[-2:] for i in range(len(Ste))]))
print(f"TEST style {acc_s:.3f} (top-2 {top2:.3f}) · pièce {acc_r:.3f}", flush=True)
cm = np.zeros((5, 5), int)
for a, b in zip(Ste, ps.argmax(1)): cm[a, b] += 1
print("confusion style (lignes = vrai):\n", cm, flush=True)
heads.save(os.path.join(OUT, "heads.keras"))

# modèle complet → TFLite
full_in = keras.Input((IMG, IMG, 3), name="image")
f = extractor(full_in)
s_out, r_out = heads(f)
full = keras.Model(full_in, [s_out, r_out])
conv = tf.lite.TFLiteConverter.from_keras_model(full)
conv.optimizations = [tf.lite.Optimize.DEFAULT]
tfl = conv.convert()
open(os.path.join(OUT, "interior_style.tflite"), "wb").write(tfl)
print("tflite", len(tfl) // 1024, "Ko", flush=True)

# vérification du modèle TFLite sur le jeu de test
it = tf.lite.Interpreter(model_content=tfl)
it.allocate_tensors()
ind = it.get_input_details()[0]
outs = it.get_output_details()
print("entrée", ind["shape"], ind["dtype"], "sorties", [(o["name"], o["shape"].tolist()) for o in outs], flush=True)
ok_s = ok_r = n = 0
for p, s, r in test:
    im = tf.image.resize(tf.cast(load(p), tf.float32), (IMG, IMG), antialias=True).numpy()[None]
    it.set_tensor(ind["index"], im.astype(np.float32))
    it.invoke()
    o = [it.get_tensor(x["index"])[0] for x in outs]
    so_ = [v for v in o if v.shape[0] == 5][0]; ro_ = [v for v in o if v.shape[0] == 4][0]
    ok_s += int(so_.argmax() == s); ok_r += int(ro_.argmax() == r); n += 1
print(f"TFLITE test style {ok_s/n:.3f} · pièce {ok_r/n:.3f}", flush=True)
json.dump({"styles": STYLES, "rooms": ROOMS, "input": IMG, "outputs": [o["name"] for o in outs],
           "test_style": acc_s, "test_style_top2": top2, "test_room": acc_r}, open(os.path.join(OUT, "labels.json"), "w"), indent=1)
print("FINI", flush=True)
