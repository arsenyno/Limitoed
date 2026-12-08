package com.pixelclawd.overlay

import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.util.TypedValue
import android.view.Gravity
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.color.DynamicColors

class PhraseEditorActivity : AppCompatActivity() {

    private fun dp(v: Int): Int = TypedValue.applyDimension(
        TypedValue.COMPLEX_UNIT_DIP,
        v.toFloat(),
        resources.displayMetrics
    ).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        DynamicColors.applyToActivityIfAvailable(this)
        super.onCreate(savedInstanceState)

        val config = ClawdConfigStore.load(this)
        val palette = AppThemeHelper.resolvePalette(this, config)

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(20))
        }
        AppThemeHelper.applyRootBackdrop(this, root, palette)

        val topBar = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        val titleTv = TextView(this).apply {
            text = "Фразы Клодика"
            textSize = 21f
            typeface = Typeface.DEFAULT_BOLD
            setTextColor(palette.onSurface)
        }
        val backBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "Назад"
            textSize = 12f
            cornerRadius = dp(14)
            setTextColor(palette.onSurface)
            setOnClickListener { finish() }
        }
        topBar.addView(titleTv, LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f))
        topBar.addView(backBtn)
        root.addView(topBar)

        val types = PhraseRepository.ActionType.values()
        var selectedType = types[0]

        val categoryScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
        }
        val categoryRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, 0, 0, dp(12))
        }
        val categoryCards = LinkedHashMap<PhraseRepository.ActionType, MaterialCardView>()

        lateinit var editText: EditText
        lateinit var subtitleTv: TextView

        fun refreshCategoryChips() {
            for ((type, card) in categoryCards) {
                val active = (type == selectedType)
                card.strokeWidth = if (active) dp(2) else dp(1)
                card.strokeColor = if (active) palette.primary else palette.outlineVariant
                card.setCardBackgroundColor(if (active) palette.secondaryContainer else palette.surfaceContainerLow)
            }
        }

        types.forEachIndexed { idx, actionType ->
            val chip = MaterialCardView(this).apply {
                radius = dp(16).toFloat()
                cardElevation = 0f
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    selectedType = actionType
                    subtitleTv.text = "${actionType.title} (${actionType.fileName}) — каждая фраза с новой строки:"
                    editText.setText(PhraseRepository.getEditableText(this@PhraseEditorActivity, selectedType))
                    refreshCategoryChips()
                }
            }
            val tv = TextView(this).apply {
                text = actionType.title
                textSize = 12.5f
                typeface = Typeface.DEFAULT_BOLD
                setTextColor(palette.onSurface)
                setPadding(dp(14), dp(9), dp(14), dp(9))
            }
            chip.addView(tv)
            categoryCards[actionType] = chip
            categoryRow.addView(chip, LinearLayout.LayoutParams(LinearLayout.LayoutParams.WRAP_CONTENT, LinearLayout.LayoutParams.WRAP_CONTENT).apply {
                if (idx < types.size - 1) marginEnd = dp(8)
            })
        }
        refreshCategoryChips()
        categoryScroll.addView(categoryRow)
        root.addView(categoryScroll)

        val editorCard = MaterialCardView(this)
        AppThemeHelper.styleCard(this, editorCard, palette, elevated = false, radiusDp = 22)

        val editorBox = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(16))
        }

        subtitleTv = TextView(this).apply {
            text = "${selectedType.title} (${selectedType.fileName}) — каждая фраза с новой строки:"
            textSize = 13f
            setTextColor(palette.onSurfaceVariant)
            setPadding(0, 0, 0, dp(10))
        }

        editText = EditText(this).apply {
            inputType = android.text.InputType.TYPE_CLASS_TEXT or
                android.text.InputType.TYPE_TEXT_FLAG_MULTI_LINE or
                android.text.InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
            minLines = 8
            maxLines = 16
            gravity = Gravity.TOP or Gravity.START
            setTextColor(palette.onSurface)
            setHintTextColor(palette.onSurfaceVariant)
            setText(PhraseRepository.getEditableText(this@PhraseEditorActivity, selectedType))
        }

        val btnRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            setPadding(0, dp(14), 0, 0)
        }
        val resetBtn = MaterialButton(this, null, com.google.android.material.R.attr.materialButtonOutlinedStyle).apply {
            text = "По умолчанию"
            cornerRadius = dp(16)
            setTextColor(palette.onSurface)
            setOnClickListener {
                PhraseRepository.resetToDefault(this@PhraseEditorActivity, selectedType)
                editText.setText(PhraseRepository.getEditableText(this@PhraseEditorActivity, selectedType))
                setResult(RESULT_OK)
                Toast.makeText(this@PhraseEditorActivity, "Фразы «${selectedType.title}» сброшены", Toast.LENGTH_SHORT).show()
            }
        }
        val saveBtn = MaterialButton(this).apply {
            text = "Сохранить"
            cornerRadius = dp(16)
            setBackgroundColor(palette.primary)
            setTextColor(Color.WHITE)
            setOnClickListener {
                PhraseRepository.saveCustomPhrases(this@PhraseEditorActivity, selectedType, editText.text.toString())
                setResult(RESULT_OK)
                Toast.makeText(this@PhraseEditorActivity, "Фразы для «${selectedType.title}» сохранены!", Toast.LENGTH_SHORT).show()
            }
        }
        btnRow.addView(resetBtn, LinearLayout.LayoutParams(0, dp(48), 1f).apply { marginEnd = dp(8) })
        btnRow.addView(saveBtn, LinearLayout.LayoutParams(0, dp(48), 1f))

        editorBox.addView(subtitleTv)
        editorBox.addView(editText)
        editorBox.addView(btnRow)
        editorCard.addView(editorBox)
        root.addView(editorCard, LinearLayout.LayoutParams(LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT))

        AppThemeHelper.styleLiquidGlassSubViews(this, root, palette)

        val scroll = ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        }
        setContentView(AppThemeHelper.wrapContentWithBackdrop(this, scroll, palette))
        AppThemeHelper.enableEdgeToEdge(this, root, palette)
    }
}
