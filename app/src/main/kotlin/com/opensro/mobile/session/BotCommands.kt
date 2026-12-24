package com.opensro.mobile.session

/**
 * JS snippets for the fork's `window.SROLean.mobile` API (see third_party/opensro-bot-lean/lean-boot.js).
 * Each returns a JSON string `{ok, running?, visible?, message?}`.
 */
object BotCommands {
    private fun call(body: String): String =
        "(function(){try{var L=window.SROLean;if(!L||!L.mobile)return JSON.stringify({ok:false,message:\"NIX is not loaded on this page yet.\"});" +
            body +
            "}catch(e){return JSON.stringify({ok:false,message:String(e)});}})()"

    val TOGGLE: String = call("return JSON.stringify({ok:true,running:!!L.mobile.toggle()});")
    val STOP: String = call("L.mobile.stop();return JSON.stringify({ok:true,running:false});")

    val RESTORE_GEAR: String = call("return JSON.stringify({ok:true,started:!!L.mobile.restoreGear()});")
    val ACCEPT_GEAR: String = call("return JSON.stringify({ok:!!L.mobile.acceptGear()});")

    fun setWindow(visible: Boolean): String =
        call("return JSON.stringify({ok:true,visible:!!L.mobile.setWindow($visible)});")

    val OPEN_AUTO = call(
        "var visible=!!L.mobile.setWindow(true);" +
            "if(visible){L.ui.show('Auto');L.ui.body.scrollTop=0;}" +
            "return JSON.stringify({ok:visible,visible:visible});"
    )

    val WINDOW_VISIBLE: String = call("return JSON.stringify({ok:true,visible:!!L.mobile.windowVisible()});")
}
