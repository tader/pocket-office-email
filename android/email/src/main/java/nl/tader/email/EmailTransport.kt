package nl.tader.email
import android.content.Context
import nl.tader.network.OfficeTransport
import org.json.JSONObject
/** Reuse the suite's encrypted server credentials; Email never sees provider tokens. */
internal interface EmailTransport{
 fun url():String
 fun configured():Boolean
 fun request(path:String,body:JSONObject?,success:(JSONObject)->Unit,failure:(String)->Unit)
}
internal class PocketEmailTransport(context:Context):EmailTransport{
 private val transport=OfficeTransport(context)
 override fun url()=transport.url()
 override fun configured()=transport.configured()
 override fun request(path:String,body:JSONObject?,success:(JSONObject)->Unit,failure:(String)->Unit)=transport.request(path,body,success,failure)
}
