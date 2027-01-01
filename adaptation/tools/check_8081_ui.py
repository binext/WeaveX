"""Run with python -B adaptation/tools/check_8081_ui.py /path/to/wechat.apk."""
import sys
import zipfile

from dexlib import Dex, iter_insns, iter_methods, u16, u32

GALLERY = "Lcom/tencent/mm/ui/chatting/gallery/ImageGalleryUI;"
CHAT = "Lcom/tencent/mm/pluginsdk/ui/chat/ChatFooter;"
MESSAGE = "Lcom/tencent/mm/storage/i9;"
BIND_CELL = "Lcom/tencent/mm/plugin/mall/ui/MallWalletSectionCellView;->c(Lci5/iw6;,Lorg/json/JSONObject;,Z,Ljava/lang/String;,Z,Lof1/z0;,Lcom/tencent/mm/plugin/wallet_core/utils/x2;)V"
MONEY = "Lcom/tencent/mm/plugin/wallet_core/ui/view/WcPayMoneyLoadingView;"
CLEANUP = f"Lo61/ba;->h({MESSAGE},Z,Lo61/ja;)V"

# Each caller must have a body and reference all listed members.
CALLS = {
    GALLERY + "->h8(I)V": [
        GALLERY + "->s3:Lcom/tencent/mm/ui/chatting/gallery/b4;",
        "Lcom/tencent/mm/ui/chatting/gallery/b4;->e(I)Lcom/tencent/mm/ui/chatting/gallery/l5;",
        "Lcom/tencent/mm/ui/chatting/gallery/l5;->a:Lyq/d;",
        "Lyq/d;->u:Lyq/b;", "Lyq/d;->v:Lyq/c;",
        "Lyq/b;->b:Landroid/widget/Button;", "Lyq/c;->c:Landroid/widget/Button;",
    ],
    GALLERY + "->Q8()I": ["Lcom/tencent/mm/ui/mogic/WxViewPager;->getCurrentItem()I"],
    "Lcom/tencent/mm/ui/chatting/gallery/le;->onPageSelected(I)V": [GALLERY + "->h8(I)V"],
    CHAT + "->r1(Landroid/content/Context;,Landroid/util/AttributeSet;)V": [
        CHAT + "->n:Landroid/widget/Button;",
        "Lcom/tencent/mm/pluginsdk/ui/chat/r2;-><init>(" + CHAT + ")V",
    ],
    "Lcom/tencent/mm/storage/j9;->Ec(" + MESSAGE + ",Z,Z)J": [],
    "Lo61/oa;->P(" + MESSAGE + ",Ljava/lang/String;,Z)V": [],
    "Lkr5/g;->h(Lp16/s0;,Lp16/c;,I,I,Z,Ljava/util/List;)V": [
        "Landroid/view/View;->getTag()Ljava/lang/Object;",
        "Lcom/tencent/mm/ui/chatting/viewitems/h0;->timeTV:Landroid/widget/TextView;",
    ],
    "Lcom/tencent/mm/modelsimple/e1;->onGYNetEnd(I,I,I,Ljava/lang/String;,Lcom/tencent/mm/network/y0;,[B)V": [CLEANUP],
    "Lmh0/s;->invokeSuspend(Ljava/lang/Object;)Ljava/lang/Object;": [CLEANUP],
    CLEANUP: [],
    MONEY + "->f(Ljava/lang/String;,Z,Z,Z)V": [],
    "Lcom/tencent/mm/plugin/mall/ui/MallWalletSectionView;->a(Lci5/oc4;,Z,Lof1/z0;,Lcom/tencent/mm/plugin/wallet_core/utils/x2;)V": [
        "Lci5/iw6;->i:Ljava/lang/String;", "balance_cell", "lqt_cell", BIND_CELL,
    ],
    BIND_CELL: ["Lcom/tencent/mm/plugin/mall/ui/MallWalletSectionCellView;->t:" + MONEY],
    "Lcom/tencent/mm/ui/FindMoreFriendsUI;->M0(Landroid/os/Bundle;)V": [
        "Lcom/tencent/mm/ui/FindMoreFriendsUI;->x:Lcom/tencent/mm/ui/base/preference/g0;",
        "Lcom/tencent/mm/ui/base/preference/g0;->l(Ljava/lang/String;,Z)Lcom/tencent/mm/ui/base/preference/CheckBoxPreference;",
    ],
    "Lcom/tencent/mm/ui/base/preference/g0;->p(Ljava/lang/String;)Z": ["Ljava/util/HashSet;->contains(Ljava/lang/Object;)Z"],
    "Lcom/tencent/mm/plugin/voip/ui/VideoActivity;->onUserLeaveHint()V": [],
    "Lcom/tencent/mm/voipmp/v2/floatcard/subfloat/VoIPMPFloatSlotContainer;->onAttachedToWindow()V": [],
    "Lpc3/t;->b(Z,Z,Z,Ltg6/l;)V": [],
}


def references(data, dex, code):
    for pos, op in iter_insns(data, code):
        if op in (0x1A, 0x1B):
            yield dex.string(u16(data, pos + 2) if op == 0x1A else u32(data, pos + 2))
        elif 0x52 <= op <= 0x6D:
            off = u32(data, 0x54) + u16(data, pos + 2) * 8
            yield (dex.type_str(u16(data, off)) + "->" + dex.string(u32(data, off + 4))
                   + ":" + dex.type_str(u16(data, off + 2)))
        elif 0x6E <= op <= 0x72 or 0x74 <= op <= 0x78:
            yield dex.method_ref(u16(data, pos + 2))


def check(apk):
    owners = {key.split("->")[0] for key in CALLS}
    missing = set(CALLS)
    with zipfile.ZipFile(apk) as archive:
        files = [f for f in archive.namelist() if f.startswith("classes") and f.endswith(".dex")]
        for file in files:
            data = archive.read(file)
            dex = Dex(data)
            for owner, _, index, code in iter_methods(data, dex):
                if not code or owner not in owners:
                    continue
                method = dex.method_ref(index)
                if method in CALLS:
                    absent = set(CALLS[method]).difference(references(data, dex, code))
                    if absent:
                        print("Missing references", method, sorted(absent))
                    else:
                        missing.discard(method)
    if missing:
        raise SystemExit("Unverified methods " + str(sorted(missing)))
    print(f"PASS {len(CALLS)} methods in {len(files)} DEX files")


if __name__ == "__main__":
    check(sys.argv[1])
