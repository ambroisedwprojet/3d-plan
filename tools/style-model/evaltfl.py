import os, csv, sys
os.environ["TF_CPP_MIN_LOG_LEVEL"] = "3"
import numpy as np, tensorflow as tf
ROOT = "/tmp/train/data/Pinterest Interior Design Images and Metadata"
STYLES = ["boho", "industrial", "minimalist", "modern", "scandinavian"]; ROOMS = ["bathroom", "bedroom", "kitchen", "living_room"]
test = []
with open(os.path.join(ROOT, "test_data.csv"), newline="", encoding="utf-8") as f:
    for r in csv.DictReader(f):
        p = os.path.join(ROOT, r["image_path"].replace("\\", "/").split("data/raw/")[-1])
        if os.path.exists(p): test.append((p, STYLES.index(r["style"]), ROOMS.index(r["room_type"])))
it = tf.lite.Interpreter(model_path=sys.argv[1]); it.allocate_tensors()
ind = it.get_input_details()[0]; outs = it.get_output_details()
ok_s = ok_r = top2 = 0; n = 0
for p, s, r in test:
    im = tf.image.resize(tf.cast(tf.io.decode_jpeg(tf.io.read_file(p), channels=3), tf.float32), (224, 224), antialias=True).numpy()
    res = []
    for x in (im, im[:, ::-1, :]):
        it.set_tensor(ind["index"], x[None].astype(np.float32)); it.invoke()
        res.append([it.get_tensor(o["index"])[0] for o in outs])
    so = sum([v for v in o if v.shape[0] == 5][0] for o in res) / 2; ro = sum([v for v in o if v.shape[0] == 4][0] for o in res) / 2
    ok_s += int(so.argmax() == s); ok_r += int(ro.argmax() == r); top2 += int(s in so.argsort()[-2:]); n += 1
print(f"{os.path.basename(sys.argv[1])}: style {ok_s/n:.3f} (top-2 {top2/n:.3f}) · pièce {ok_r/n:.3f} · {n} images de test, avec reflet")
