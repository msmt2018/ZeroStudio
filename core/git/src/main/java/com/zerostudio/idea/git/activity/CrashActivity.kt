package com.zerostudio.idea.git.activity

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.zerostudio.idea.git.compose.AppIcon
import com.zerostudio.idea.git.compose.GoToTopAndGoToBottomFab
import com.zerostudio.idea.git.compose.MyHorizontalDivider
import com.zerostudio.idea.git.compose.MySelectionContainer
import com.zerostudio.idea.git.compose.SingleLineCardButton
import com.zerostudio.idea.git.compose.SpacerRow
import com.zerostudio.idea.git.constants.IntentCons
import com.zerostudio.idea.git.R
import com.zerostudio.idea.git.base.BaseComposeActivity
import com.zerostudio.idea.git.screen.content.homescreen.innerpage.reportBugsLink
import com.zerostudio.idea.git.style.MyStyleKt
import com.zerostudio.idea.git.ui.theme.InitContent
import com.zerostudio.idea.git.utils.ActivityUtil
import com.zerostudio.idea.git.utils.MyLog
import com.zerostudio.idea.git.utils.baseVerticalScrollablePageModifier
import com.zerostudio.idea.git.utils.showToast


private const val TAG = "CrashActivity"


class CrashActivity : BaseComposeActivity() {
    companion object {
        val ACTION_SHOW_ERR_MSG = IntentCons.Action.SHOW_ERR_MSG
        const val INTENT_EXTRA_KEY_ERR_MSG = IntentCons.ExtrasKey.errMsg


        fun start(fromActivity: Activity, errMsg:String) {
            val intent = Intent(ACTION_SHOW_ERR_MSG).apply {
                //携带错误信息
                putExtra(INTENT_EXTRA_KEY_ERR_MSG, errMsg)
                setClass(fromActivity, CrashActivity::class.java)
            }

            fromActivity.startActivity(intent)
        }

        private fun getErrMsg(intent: Intent):String {
            return intent.extras?.getString(INTENT_EXTRA_KEY_ERR_MSG) ?: ""
        }

    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val funName = "onCreate"

        init(TAG)


        MyLog.d(TAG, "#onCreate called")

        val errMsg = getErrMsg(intent)


        setContent {
            InitContent(applicationContext) {
                MainCompose(activity = this, appContext = applicationContext, errMsg) {
                    finish()
                }
            }
        }

    }


}


@Composable
private fun MainCompose(activity: Activity, appContext: Context, errMsg: String, exit:()->Unit) {
    val activityContext = LocalContext.current
    val clipboardManager = LocalClipboardManager.current
    val scope = rememberCoroutineScope()

    val spacerHeight = 20.dp
    val errMsgZonePadding = 20.dp

    val scrollState = rememberScrollState()
    //设为true，默认显示fab，可临时隐藏，超时后将再次显示
    val showFab = rememberSaveable { mutableStateOf(true) }
    val lastScrollPosition = rememberSaveable { mutableStateOf(0) }

    Scaffold(
        floatingActionButton = {
            if(showFab.value) {
                GoToTopAndGoToBottomFab(
                    scope = scope,
                    listState = scrollState,
                    listLastPosition = lastScrollPosition,
                    showFab = showFab
                )
            }
        }
    ) { contentPadding ->
        Column(
            modifier = Modifier
                .baseVerticalScrollablePageModifier(contentPadding, scrollState)
            ,
            horizontalAlignment = Alignment.CenterHorizontally,

        ) {
            Spacer(Modifier.height(spacerHeight))
            AppIcon()
            Spacer(Modifier.height(spacerHeight))

            Text("App Crashed!!", fontSize = 30.sp)

            MySelectionContainer {
                Text(errMsg, color = MyStyleKt.TextColor.error(), modifier = Modifier.padding(errMsgZonePadding))
            }

            MyHorizontalDivider()
            Spacer(Modifier.height(spacerHeight))


            SingleLineCardButton(
                text = stringResource(R.string.copy)
            ) {
                clipboardManager.setText(AnnotatedString(errMsg))
                showToast(activityContext, activityContext.getString(R.string.copied))
            }

            Spacer(Modifier.height(spacerHeight))

            SingleLineCardButton(
                text = stringResource(R.string.report_bugs)
            ) {
                ActivityUtil.openUrl(activityContext, reportBugsLink)
            }

            Spacer(Modifier.height(spacerHeight))

            SingleLineCardButton(
                text = stringResource(R.string.restart_app)
            ) {
                //启动App主Activity
                //注：必须传Activity，applicationContext无法启动Activity，可能需要悬浮窗权限，但也不一定，总之一般通过Activity启动Activity是没问题的
                startMainActivity(activity)

                //退出CrashActivity（当前Activity）
                exit()
            }

            Spacer(Modifier.height(spacerHeight))

            SingleLineCardButton(
                text = stringResource(R.string.exit)
            ) {
                exit()
            }

            SpacerRow()
        }
    }

}
