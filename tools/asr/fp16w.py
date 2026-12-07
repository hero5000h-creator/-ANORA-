"""Stores an ONNX model's large float weights as float16, each turned back into float32 by a Cast node at load.
The model computes in float32 exactly as before (the weights lose only their last bits), the file is half the
size, and it decodes right on every ONNX Runtime version (the published int8 files decode wrong on ORT < 1.25,
which the app must keep: see android/app/build.gradle).
python3 tools/asr/fp16w.py in.onnx out.onnx"""
import sys
import numpy as np
import onnx
from onnx import helper, numpy_helper, TensorProto

m = onnx.load(sys.argv[1])
g = m.graph
keep, casts = [], []
for t in g.initializer:
    a = numpy_helper.to_array(t)
    if t.data_type == TensorProto.FLOAT and a.size >= 1024:
        h = numpy_helper.from_array(a.astype(np.float16), t.name + '_h')
        keep.append(h)
        casts.append(helper.make_node('Cast', [t.name + '_h'], [t.name], to=TensorProto.FLOAT, name=t.name + '_cast'))
    else:
        keep.append(t)
del g.initializer[:]
g.initializer.extend(keep)
nodes = list(g.node)
del g.node[:]
g.node.extend(casts + nodes)
onnx.save(m, sys.argv[2])
print('saved', sys.argv[2])
