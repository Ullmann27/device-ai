package at.heinz.deviceai.documents.studio

import android.app.Activity
import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintJob
import android.print.PrintJobInfo
import android.print.PrintManager
import android.webkit.RenderProcessGoneDetail
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient

/**
 * The way from a studio page to a PDF on the phone (board decision 031, way A): the page is loaded into an offscreen
 * WebView – no script, no network, no file access beyond the app's own assets – and handed to Android's print
 * dialog. There the owner chooses „Als PDF speichern“ with the folder (Downloads, Google Drive, …) or a printer.
 * Nothing is written without that choice. Afterwards the print job's state is read back and reported as it is.
 *
 * Page size: A4 for report, project folder and brief; the slide size 13.333 × 7.5 in for a presentation. The page's
 * own `@page` rule says the same; whether a print service offers the slide size is up to the service.
 *
 * Every method runs on the UI thread.
 */
internal class AndroidStudioPrinter(private val activity: Activity) {
    private val main = Handler(Looper.getMainLooper())

    private inner class Running(val job: StudioPrintJob, val done: (StudioPrintOutcome) -> Unit) {
        var webView: WebView? = null
        var printJob: PrintJob? = null
        var printing = false
        var finished = false
        var adapterFinishedAt = 0L

        fun finish(outcome: StudioPrintOutcome) {
            if (finished) return
            finished = true
            if (running === this) running = null
            main.post { webView?.destroy(); webView = null }
            done(outcome)
        }
    }

    /** Strong reference while a job runs: the WebView and the adapter must live until Android is done with them. */
    private var running: Running? = null

    fun print(job: StudioPrintJob, done: (StudioPrintOutcome) -> Unit) {
        if (running != null) { done(StudioPrintOutcome.Unavailable("Ein Druckauftrag ist noch offen.")); return }
        if (activity.isFinishing || activity.isDestroyed) { done(StudioPrintOutcome.Unavailable("Die App wird gerade geschlossen.")); return }
        val manager = activity.getSystemService(Context.PRINT_SERVICE) as? PrintManager
        if (manager == null) { done(StudioPrintOutcome.Unavailable("Android bietet auf diesem Gerät keinen Druckdienst an.")); return }
        val run = Running(job, done)
        val view = try {
            WebView(activity)
        } catch (error: Throwable) {
            done(StudioPrintOutcome.Unavailable("Die Druckansicht (Android System WebView) ist nicht verfügbar."))
            return
        }
        running = run
        run.webView = view
        view.settings.apply {
            javaScriptEnabled = false
            // The page reads only its fonts from the app's assets; those stay readable without file access.
            allowFileAccess = false
            allowContentAccess = false
            blockNetworkLoads = true
        }
        view.webViewClient = object : WebViewClient() {
            override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean = true

            override fun onPageFinished(view: WebView?, url: String?) {
                if (run.printing || run.finished) return
                run.printing = true
                start(run, manager)
            }

            override fun onRenderProcessGone(view: WebView?, detail: RenderProcessGoneDetail?): Boolean {
                run.finish(StudioPrintOutcome.Failed("Die Druckansicht ist abgestürzt; es wurde nichts gespeichert."))
                return true
            }
        }
        // A page that never finishes loading must not hold the printer forever.
        main.postDelayed({
            if (!run.printing && !run.finished) run.finish(StudioPrintOutcome.Failed("Die Druckansicht wurde nicht fertig geladen."))
        }, LOAD_TIMEOUT_MILLIS)
        view.loadDataWithBaseURL(StudioHtmlRenderer.ANDROID_BASE, job.html, "text/html", "utf-8", null)
    }

    private fun start(run: Running, manager: PrintManager) {
        val view = run.webView ?: return
        val inner = view.createPrintDocumentAdapter(run.job.name)
        // The WebView's own adapter does the layout and writing; this one only learns when the dialog is done.
        val adapter = object : PrintDocumentAdapter() {
            override fun onStart() = inner.onStart()

            override fun onLayout(oldAttributes: PrintAttributes?, newAttributes: PrintAttributes?,
                                  cancellationSignal: CancellationSignal?, callback: PrintDocumentAdapter.LayoutResultCallback?,
                                  extras: Bundle?) = inner.onLayout(oldAttributes, newAttributes, cancellationSignal, callback, extras)

            override fun onWrite(pages: Array<out PageRange>?, destination: ParcelFileDescriptor?,
                                 cancellationSignal: CancellationSignal?, callback: PrintDocumentAdapter.WriteResultCallback?) =
                inner.onWrite(pages, destination, cancellationSignal, callback)

            override fun onFinish() {
                inner.onFinish()
                main.post {
                    run.adapterFinishedAt = System.currentTimeMillis()
                    watch(run, 0)
                }
            }
        }
        val attributes = PrintAttributes.Builder()
            .setMediaSize(if (run.job.template == StudioTemplate.PRESENTATION) SLIDE else PrintAttributes.MediaSize.ISO_A4)
            .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
            .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
            .build()
        try {
            run.printJob = manager.print(run.job.name, adapter, attributes)
        } catch (error: RuntimeException) {
            run.finish(StudioPrintOutcome.Unavailable("Android hat den Druckdialog nicht geöffnet" +
                (error.message?.let { " ($it)" } ?: "") + "."))
        }
        // Android hands out no job when it cannot show the dialog (printing switched off, the app is closing, the
        // dialog could not be started). Then no dialog will ever end: without this the printer would stay „busy“ and
        // refuse every later print.
        if (run.printJob == null) run.finish(StudioPrintOutcome.Unavailable("Android hat den Druckdialog nicht geöffnet."))
    }

    /** Reads the job's state after the dialog closed, about once a second, until it is final or the wait is over. */
    private fun watch(run: Running, round: Int) {
        if (run.finished) return
        val job = run.printJob
        if (job == null) { run.finish(StudioPrintOutcome.Cancelled); return }
        // Android declares the info non-null; a platform that still hands out none throws, and that counts as unknown.
        val state: Int? = try { job.info.state } catch (error: RuntimeException) { null }
        when (state) {
            PrintJobInfo.STATE_COMPLETED -> { run.finish(StudioPrintOutcome.Completed); return }
            PrintJobInfo.STATE_CANCELED -> { run.finish(StudioPrintOutcome.Cancelled); return }
            PrintJobInfo.STATE_FAILED -> { run.finish(StudioPrintOutcome.Failed("Android meldet den Auftrag als fehlgeschlagen.")); return }
        }
        // A job still „created“ after the dialog closed was never handed on: the dialog was left without saving.
        if ((state == null || state == PrintJobInfo.STATE_CREATED) && round >= CREATED_ROUNDS) {
            run.finish(StudioPrintOutcome.Cancelled)
            return
        }
        if (round >= WATCH_ROUNDS) { run.finish(StudioPrintOutcome.Pending); return }
        main.postDelayed({ watch(run, round + 1) }, WATCH_STEP_MILLIS)
    }

    companion object {
        private const val LOAD_TIMEOUT_MILLIS = 20_000L
        private const val WATCH_STEP_MILLIS = 1_000L
        private const val WATCH_ROUNDS = 15
        private const val CREATED_ROUNDS = 3

        /** 13.333 × 7.5 inches – the slide of the presentation template (338.67 × 190.5 mm), in thousandths of an inch. */
        val SLIDE: PrintAttributes.MediaSize = PrintAttributes.MediaSize("continuum_slide_16_9", "Folie 16:9", 13_333, 7_500)
    }
}
