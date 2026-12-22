"""The harakat judge's model on this machine: time of one step (520 ms of speech), with LiteRT's fast kernels and with
its plain ones, and whether both hear the same.  python tests/qasr/muaalem_time.py <dir of tools/muaalem.sh>"""
import sys
import time
import numpy as np
from ai_edge_litert.interpreter import Interpreter, OpResolverType

path = sys.argv[1] + '/model.tflite'
heard = {}
for name, threads in (('fast', 1), ('fast', 2), ('plain', 2), ('plain', 3)):
    kw = {} if name == 'fast' else {'experimental_op_resolver_type': OpResolverType.BUILTIN_WITHOUT_DEFAULT_DELEGATES}
    m = Interpreter(path, num_threads=threads, **kw)
    m.allocate_tensors()
    i, o = m.get_input_details(), m.get_output_details()
    mem = [np.zeros(d['shape'], d['dtype']) for d in i[1:]]
    r = np.random.RandomState(1)
    ids, t = [], []
    for k in range(24):
        for d, v in zip(i, [r.randn(1, 80, 57).astype(np.float32)] + mem): m.set_tensor(d['index'], v)
        t0 = time.time()
        m.invoke()
        t.append(time.time() - t0)
        ids += list(m.get_tensor(o[4]['index'])[0].argmax(-1))
        mem = [m.get_tensor(o[j]['index']).copy() for j in (12, 13, 14)]
    heard[name] = ids
    print(f'{name} {threads} threads: {1000 * float(np.median(t)):.0f} ms a step of 520', flush=True)
same = np.mean([a == b for a, b in zip(heard['fast'], heard['plain'])])
print(f'same symbol in {same:.0%} of the frames')
