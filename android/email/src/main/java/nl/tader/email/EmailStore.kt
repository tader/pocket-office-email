package nl.tader.email
import android.content.Context
import android.content.ContentValues
import android.database.sqlite.*
import org.json.*

/** Cache and drafts are partitioned by server and account; provider tokens never live here. */
class EmailStore(context:Context):SQLiteOpenHelper(context,"email.sqlite",null,1),java.io.Closeable{
 override fun onCreate(db:SQLiteDatabase){db.execSQL("CREATE TABLE cache(scope TEXT,id TEXT,data TEXT,PRIMARY KEY(scope,id))");db.execSQL("CREATE TABLE drafts(scope TEXT,id TEXT,data TEXT,PRIMARY KEY(scope,id))");db.execSQL("CREATE TABLE outbox(id TEXT PRIMARY KEY,scope TEXT,body TEXT,status TEXT)")}
 override fun onUpgrade(db:SQLiteDatabase,old:Int,new:Int){}
 fun cache(scope:String,id:String,value:JSONObject){writableDatabase.insertWithOnConflict("cache",null,ContentValues().apply{put("scope",scope);put("id",id);put("data",value.toString())},SQLiteDatabase.CONFLICT_REPLACE)}
 fun cached(scope:String,id:String):JSONObject?=readableDatabase.rawQuery("SELECT data FROM cache WHERE scope=? AND id=?",arrayOf(scope,id)).use{if(it.moveToFirst())JSONObject(it.getString(0))else null}
 fun draft(scope:String,id:String):JSONObject?=readableDatabase.rawQuery("SELECT data FROM drafts WHERE scope=? AND id=?",arrayOf(scope,id)).use{if(it.moveToFirst())JSONObject(it.getString(0))else null}
 fun draft(scope:String,id:String,value:JSONObject){writableDatabase.insertWithOnConflict("drafts",null,ContentValues().apply{put("scope",scope);put("id",id);put("data",value.toString())},SQLiteDatabase.CONFLICT_REPLACE)}
 fun clearDraft(scope:String,id:String,expected:JSONObject){writableDatabase.delete("drafts","scope=? AND id=? AND data=?",arrayOf(scope,id,expected.toString()))}
 fun reserve(scope:String,body:JSONObject){writableDatabase.insertOrThrow("outbox",null,ContentValues().apply{put("id",body.getString("opId"));put("scope",scope);put("body",body.toString());put("status","uncertain")})}
 fun outcome(id:String,status:String){val db=writableDatabase;db.beginTransaction();try{val row=db.rawQuery("SELECT scope,body FROM outbox WHERE id=?",arrayOf(id)).use{c->if(c.moveToFirst())c.getString(0) to JSONObject(c.getString(1))else null};db.update("outbox",ContentValues().apply{put("status",status)},"id=?",arrayOf(id));if(status=="accepted"&&row!=null){val body=row.second;if(body.has("draftId")&&body.optJSONObject("draft")!=null)db.delete("drafts","scope=? AND id=? AND data=?",arrayOf(row.first,body.getString("draftId"),body.getJSONObject("draft").toString()))};db.setTransactionSuccessful()}finally{db.endTransaction()}}
 fun blockedDraft(scope:String,key:String,version:String):Boolean=readableDatabase.rawQuery("SELECT body,status FROM outbox WHERE scope=? AND status IN ('uncertain','accepted')",arrayOf(scope)).use{c->var found=false;while(c.moveToNext()){val body=JSONObject(c.getString(0));if(body.optString("draftId")==key&&(c.getString(1)=="uncertain"||body.optJSONObject("draft")?.optString("version")==version)){found=true;break}};found}
 fun uncertainDraft(scope:String,key:String):Boolean=readableDatabase.rawQuery("SELECT body FROM outbox WHERE scope=? AND status='uncertain'",arrayOf(scope)).use{c->var found=false;while(c.moveToNext()){if(JSONObject(c.getString(0)).optString("draftId")==key){found=true;break}};found}
 fun outbox(scope:String):List<JSONObject> = readableDatabase.rawQuery("SELECT id,body,status FROM outbox WHERE scope=? ORDER BY rowid DESC LIMIT 100",arrayOf(scope)).use{c->buildList{while(c.moveToNext())add(JSONObject().put("id",c.getString(0)).put("body",JSONObject(c.getString(1))).put("status",c.getString(2)))}}
}
