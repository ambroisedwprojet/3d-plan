package com.ambroise.plan3d.scenarios.t11

import com.ambroise.plan3d.inspi.*

var fails = 0
fun check(name: String, ok: Boolean) { println((if (ok) "ok   " else "FAIL ") + name); if (!ok) fails++ }

fun main() {
    val bing = """
<div class="imgpt"><a class="iusc" style="height:180px;width:270px" m="{&quot;sid&quot;:&quot;&quot;,&quot;cturl&quot;:&quot;&quot;,&quot;cid&quot;:&quot;abc&quot;,&quot;purl&quot;:&quot;https://www.ikea.com/fr/fr/p/canape-3-places-beige&quot;,&quot;murl&quot;:&quot;https://www.ikea.com/fr/fr/images/products/canape.jpg?f=xl&quot;,&quot;turl&quot;:&quot;https://tse1.mm.bing.net/th?id=OIP.aaa&amp;pid=15.1&quot;,&quot;md5&quot;:&quot;x&quot;,&quot;shkey&quot;:&quot;&quot;,&quot;t&quot;:&quot;Canapé 3 places &amp; coussins&quot;,&quot;mid&quot;:&quot;&quot;,&quot;desc&quot;:&quot;&quot;}" mad="{}" href="/images/search?view=detailV2"></a></div>
<div class="imgpt"><a class="iusc" m="{&quot;purl&quot;:&quot;https://www.maisonsdumonde.com/FR/fr/p/canape-lin&quot;,&quot;murl&quot;:&quot;https://media.mdm.com/canape-lin.jpg&quot;,&quot;turl&quot;:&quot;https://tse2.mm.bing.net/th?id=OIP.bbb&amp;pid=15.1&quot;,&quot;t&quot;:&quot;Canapé en lin&quot;}" href="#"></a></div>
<div class="imgpt"><a class="iusc" m="{&quot;purl&quot;:&quot;https://www.ikea.com/x&quot;,&quot;murl&quot;:&quot;https://www.ikea.com/fr/fr/images/products/canape.jpg?f=xl&quot;,&quot;turl&quot;:&quot;https://tse1.mm.bing.net/th?id=dup&quot;}" href="#"></a></div>
"""
    val r = WebImageSearch.parseBing(bing)
    check("Bing : 2 images (doublon écarté) — ${r.size}", r.size == 2)
    check("Bing : grande image", r.getOrNull(0)?.full == "https://www.ikea.com/fr/fr/images/products/canape.jpg?f=xl")
    check("Bing : vignette (&amp; décodé)", r.getOrNull(0)?.thumb == "https://tse1.mm.bing.net/th?id=OIP.aaa&pid=15.1")
    check("Bing : page du produit et site", r.getOrNull(0)?.page == "https://www.ikea.com/fr/fr/p/canape-3-places-beige" && r[0].site == "ikea.com")
    check("Bing : titre", r.getOrNull(0)?.title == "Canapé 3 places & coussins")
    val raw = "xx murl&quot;:&quot;https://a.com/1.jpg&quot;,&quot;turl&quot;:&quot;https://t.com/1&quot; yy murl&quot;:&quot;https://b.com/2.png&quot;"
    val r2 = WebImageSearch.parseBing(raw)
    check("Bing (secours) : liens bruts", r2.size == 2 && r2[0].thumb == "https://t.com/1" && r2[1].thumb == "https://b.com/2.png")
    val duck = """{"query":"canape","results":[{"height":800,"image":"https:\/\/cdn.shop.fr\/canape.jpg","source":"Bing","thumbnail":"https:\/\/tse4.mm.bing.net\/th?id=OIP.c","title":"Canapé","url":"https:\/\/shop.fr\/canape","width":1200},{"image":"data:x","thumbnail":"","title":"bad"}]}"""
    val r3 = WebImageSearch.parseDuck(duck)
    check("DuckDuckGo : 1 image valide", r3.size == 1 && r3[0].full == "https://cdn.shop.fr/canape.jpg" && r3[0].page == "https://shop.fr/canape" && r3[0].site == "shop.fr")
    check("page vide → aucun résultat", WebImageSearch.parseBing("<html></html>").isEmpty() && WebImageSearch.parseDuck("oops").isEmpty())
    println(if (fails == 0) "TOUS LES TESTS RECHERCHE PASSENT" else "$fails ÉCHEC(S)")
}
