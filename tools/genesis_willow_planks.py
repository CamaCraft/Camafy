# The planks of VS Genesis' Withering Willow: Genesis 0.7.3 registers the block without a texture.
# Drawn here from nothing but the colours of the willow log's own cut face (withering_willow_log_top.png).
import random, sys
from PIL import Image
LIGHT = (110, 93, 94); BASE_A = (102, 86, 87); BASE_B = (100, 82, 83); BASE_C = (98, 79, 80)
MID_A = (84, 67, 68); MID_B = (82, 64, 65); SEAM = (70, 54, 56); DEEP = (58, 43, 46)
random.seed(73)
im = Image.new("RGBA", (16, 16))
px = im.load()
joints = {0: 11, 1: 4, 2: 13, 3: 7}          # where each board is cut
for board in range(4):
    top = board * 4
    for x in range(16):
        # the grain: long runs of one shade along a board
        for row in range(3):
            y = top + row
            run = (x + board * 5 + row * 3) // (3 + (board + row) % 3)
            shade = [BASE_A, BASE_B, BASE_A, BASE_C, BASE_B][run % 5]
            if row == 0 and (x * 7 + board * 3) % 11 < 4: shade = LIGHT
            if row == 2 and (x * 5 + board) % 9 < 3: shade = MID_A
            if random.random() < 0.07: shade = MID_B if row else BASE_C
            px[x, y] = shade + (255,)
        px[x, top + 3] = (SEAM if (x + board) % 6 else DEEP) + (255,)
    j = joints[board]
    for row in range(3):
        px[j, top + row] = (SEAM if row < 2 else DEEP) + (255,)
        px[(j + 1) % 16, top + row] = (LIGHT if row == 0 else BASE_A) + (255,)
im.save(sys.argv[1])
im.resize((192, 192), Image.NEAREST).save(sys.argv[1].replace(".png", "_big.png"))
