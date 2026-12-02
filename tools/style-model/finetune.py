import os, csv, json, time
os.environ["TF_CPP_MIN_LOG_LEVEL"] = "2"
import numpy as np, tensorflow as tf, keras
from keras import layers
ROOT = "/tmp/train/data/Pinterest Interior Design Images and Metadata"
OUT = "/tmp/train/out"
STYLES = ["boho", "industrial", "minimalist", "modern", "scandinavian"]
ROOMS = ["bathroom", "bedroom", "kitchen", "living_room"]
IMG = 224
def rows(name):
    out = []
    with open(os.path.join(ROOT, name), newline="", encoding="utf-8") as f:
        for r in csv.DictReader(f):
            p = os.path.join(ROOT, r["image_path"].replace("\\", "/").split("data/raw/")[-1])
            if os.path.exists(p): out.append((p, STYLES.index(r["style"]), ROOMS.index(r["room_type"])))
    return out
train, val, test = rows("train_data.csv"), rows("val_data.csv"), rows("test_data.csv")
def ds(items, training):
    paths = [p for p, _, _ in items]; s = [a for _, a, _ in items]; r = [b for _, _, b in items]
    d = tf.data.Dataset.from_tensor_slices((paths, s, r))
    if training: d = d.shuffle(len(items), seed=1, reshuffle_each_iteration=True)
    def load(p, s, r):
        im = tf.cast(tf.io.decode_jpeg(tf.io.read_file(p), channels=3), tf.float32)
        if training:
            h = tf.shape(im)[0]; w = tf.shape(im)[1]
            sc = tf.random.uniform([], 0.65, 1.0)
            ch = tf.cast(tf.cast(h, tf.float32) * sc, tf.int32); cw = tf.cast(tf.cast(w, tf.float32) * sc, tf.int32)
            im = tf.image.random_crop(im, tf.stack([ch, cw, 3]))
            im = tf.image.random_flip_left_right(im)
            im = tf.image.random_brightness(im, 18.0)
            im = tf.image.random_saturation(im, 0.85, 1.15)
        im = tf.image.resize(im, (IMG, IMG), antialias=True)
        return tf.clip_by_value(im, 0, 255), {"style": s, "room": r}
    return d.map(load, num_parallel_calls=2).batch(32).prefetch(2)
base = keras.applications.MobileNetV2(input_shape=(IMG, IMG, 3), include_top=False, weights=None)
base.load_weights("/tmp/train/weights/mobilenet_v2_1.0_224_no_top.h5")
heads = keras.models.load_model(os.path.join(OUT, "heads.keras"))
inp = keras.Input((IMG, IMG, 3), name="image")
x = layers.Rescaling(1 / 127.5, offset=-1)(inp)
x = base(x)
f = layers.GlobalAveragePooling2D()(x)
s_out, r_out = heads(f)
s_out = layers.Identity(name="style")(s_out); r_out = layers.Identity(name="room")(r_out)
model = keras.Model(inp, [s_out, r_out])
trainable = False
for l in base.layers:
    if l.name.startswith("block_13"): trainable = True
    l.trainable = trainable and not isinstance(l, layers.BatchNormalization)
model.compile(optimizer=keras.optimizers.Adam(5e-5), loss={"style": "sparse_categorical_crossentropy", "room": "sparse_categorical_crossentropy"},
              loss_weights={"style": 1.0, "room": 0.5}, metrics={"style": "accuracy", "room": "accuracy"})
dtr, dva, dte = ds(train, True), ds(val, False), ds(test, False)
r0 = model.evaluate(dte, verbose=0, return_dict=True)
print("avant réglage fin", {k: round(v, 3) for k, v in r0.items() if "acc" in k}, flush=True)
best = -1; t0 = time.time()
for ep in range(7):
    model.fit(dtr, epochs=1, verbose=0)
    rv = model.evaluate(dva, verbose=0, return_dict=True)
    print(f"époque {ep+1} ({time.time()-t0:.0f}s) val style {rv['style_accuracy']:.3f} pièce {rv['room_accuracy']:.3f}", flush=True)
    if rv["style_accuracy"] > best:
        best = rv["style_accuracy"]; model.save(os.path.join(OUT, "finetuned.keras"))
model = keras.models.load_model(os.path.join(OUT, "finetuned.keras"))
rt = model.evaluate(dte, verbose=0, return_dict=True)
print("TEST réglage fin", {k: round(v, 3) for k, v in rt.items() if "acc" in k}, flush=True)
conv = tf.lite.TFLiteConverter.from_keras_model(model)
conv.optimizations = [tf.lite.Optimize.DEFAULT]
open(os.path.join(OUT, "interior_style_ft.tflite"), "wb").write(conv.convert())
json.dump({"test_style": rt["style_accuracy"], "test_room": rt["room_accuracy"]}, open(os.path.join(OUT, "ft.json"), "w"))
print("FINI", flush=True)
