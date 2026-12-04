package bg.tradepulse24.engine

/** Подменя мрежата: всеки URL се насочва към отговор по първото съвпадение на част от адреса. */
class FakeHttp(private val routes: MutableList<Pair<String, (String, String?) -> HttpResponse>> = mutableListOf()) : Http {
    val calls = ArrayList<String>()
    fun on(part: String, response: (String, String?) -> HttpResponse) = apply { routes.add(part to response) }
    fun on(part: String, code: Int, body: String) = on(part) { _, _ -> HttpResponse(code, body) }
    private fun answer(url: String, body: String?): HttpResponse {
        calls.add(url)
        return routes.firstOrNull { url.contains(it.first) }?.second?.invoke(url, body) ?: HttpResponse(404, "no route")
    }
    override fun get(url: String, headers: Map<String, String>, timeoutMs: Int) = answer(url, null)
    override fun post(url: String, body: String, headers: Map<String, String>, timeoutMs: Int) = answer(url, body)
}
