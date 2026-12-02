package com.lungan.noteapp.ui.screens

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lungan.noteapp.core.ExpressionEvaluator
import com.lungan.noteapp.core.GraphPlotter
import com.lungan.noteapp.ui.theme.HandwrittenTitle
import com.lungan.noteapp.ui.theme.Paper
import net.objecthunter.exp4j.ExpressionBuilder

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GraphScreen(
    expression: String,
    onBack: () -> Unit
) {
    var editable by remember { mutableStateOf(expression) }

    val fn: (Double) -> Double = remember(editable) {
        try {
            val cleaned = ExpressionEvaluator.sanitize(editable)
            val builder = ExpressionBuilder(cleaned)
                .variables("x", "pi", "e", "tau")
            ExpressionEvaluator.extraFunctions.forEach { builder.function(it) }
            val expr = builder.build()
            expr.setVariable("pi", Math.PI)
            expr.setVariable("e", Math.E)
            expr.setVariable("tau", 2 * Math.PI)
            val evaluator: (Double) -> Double = { x: Double ->
                expr.setVariable("x", x)
                expr.evaluate()
            }
            evaluator
        } catch (t: Throwable) {
            { _ -> Double.NaN }
        }
    }

    Scaffold(
        containerColor = Paper,
        topBar = {
            TopAppBar(
                title = { Text("Plot", style = HandwrittenTitle) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Paper)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier.fillMaxSize().padding(padding).padding(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = editable,
                onValueChange = { editable = it },
                label = { Text("y = f(x)") },
                modifier = Modifier.fillMaxWidth()
            )
            Box(
                modifier = Modifier.fillMaxWidth().weight(1f)
            ) {
                GraphPlotter(fn = fn)
            }
        }
    }
}
