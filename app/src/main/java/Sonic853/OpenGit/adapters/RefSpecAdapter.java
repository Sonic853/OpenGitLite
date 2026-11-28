package com.Sonic853.OpenGit.adapters;

import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ArrayAdapter;
import android.widget.TextView;
import com.Sonic853.OpenGit.R;
import com.Sonic853.OpenGit.data.TypedRefSpec;
import com.Sonic853.OpenGit.utils.FontUtils;
import java.util.List;

public class RefSpecAdapter extends ArrayAdapter<TypedRefSpec> {
    public RefSpecAdapter(Context context, List<TypedRefSpec> refSpecs) {
        super(context, 0, refSpecs);
    }

    @Override
    public View getView(int position, View convertView, ViewGroup parent) {
        if (convertView == null) {
            convertView = LayoutInflater.from(getContext()).inflate(R.layout.item_refspec, parent, false);
            FontUtils.setRobotoFont(getContext(), convertView);
        }
        TypedRefSpec refspec = getItem(position);
        TextView textRefspec = (TextView) convertView.findViewById(R.id.text_refspec);
        textRefspec.setText(refspec.getRefSpec().toString());
        TextView textType = (TextView) convertView.findViewById(R.id.text_type);
        textType.setText(refspec.getType() == TypedRefSpec.TYPE.FETCH ? R.string.label_fetch : R.string.label_push);
        return convertView;
    }

    @Override
    public boolean hasStableIds() {
        return true;
    }
}
