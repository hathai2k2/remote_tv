package com.study.zazatvremote.core.ir.protocol

import com.study.zazatvremote.core.ir.IrSignal
import com.study.zazatvremote.domain.model.IrKeySpec

interface IrProtocolEncoder {
    fun encode(spec: IrKeySpec): Result<IrSignal>
}
