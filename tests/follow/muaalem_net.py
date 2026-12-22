"""The harakat judge's two networks for the replay (Bridge.java, MU_NET): the same files as on the phone, run by
Python's LiteRT.  python tests/follow/muaalem_net.py <dir with model.tflite and mel.tflite> [plain]
plain: without the fast kernels (XNNPACK), as MuaalemService does on phones where they are not trusted.
stdin: 'M' + 8680 floats -> 80x55 floats; 'S' + 80x57 floats -> 13x44 floats; 'R' forgets what was heard."""
import sys
import numpy as np
from ai_edge_litert.interpreter import Interpreter, OpResolverType

D, plain = sys.argv[1], 'plain' in sys.argv[2:]
kw = {'experimental_op_resolver_type': OpResolverType.BUILTIN_WITHOUT_DEFAULT_DELEGATES} if plain else {}
mel = Interpreter(D + '/mel.tflite', num_threads=1, **kw)
model = Interpreter(D + '/model.tflite', num_threads=1, **kw)
for m in (mel, model): m.allocate_tensors()
pi, po, mi, mo = mel.get_input_details(), mel.get_output_details(), model.get_input_details(), model.get_output_details()
zero = lambda: [np.zeros(d['shape'], d['dtype']) for d in mi[1:]]
mem = zero()
i, o = sys.stdin.buffer, sys.stdout.buffer
while True:
    c = i.read(1)
    if not c: break
    if c == b'R':
        mem = zero()
    elif c == b'M':
        mel.set_tensor(pi[0]['index'], np.frombuffer(i.read(8680 * 4), '<f4')[None])
        mel.set_tensor(pi[1]['index'], np.array([8680], np.int32))
        mel.invoke()
        o.write(mel.get_tensor(po[0]['index']).astype('<f4').tobytes()); o.flush()
    elif c == b'S':
        model.set_tensor(mi[0]['index'], np.frombuffer(i.read(80 * 57 * 4), '<f4').reshape(1, 80, 57))
        for d, v in zip(mi[1:], mem): model.set_tensor(d['index'], v)
        model.invoke()
        mem = [model.get_tensor(mo[k]['index']).copy() for k in (12, 13, 14)]
        o.write(model.get_tensor(mo[4]['index']).astype('<f4').tobytes()); o.flush()
